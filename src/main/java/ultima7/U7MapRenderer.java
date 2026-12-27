package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.maps.MapRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Disposable;
import java.util.ArrayList;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Collections;
import ultima7.GameData.Chunk;
import ultima7.GameData.Frame;
import static ultima7.GameData.MAP_TILE_HEIGHT;
import static ultima7.GameData.MAP_TILE_WIDTH;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.GameData.Region;
import ultima7.GameData.Shape;
import static ultima7.GameData.TILE_DIM;

public class U7MapRenderer implements MapRenderer, Disposable {

    private float stateTime = 0;
    private final GameData game;
    private java.util.function.Predicate<ObjectEntry> invisible = actor -> false;

    private java.util.function.Predicate<ObjectEntry> partyMember = actor -> false;

    void setInvisible(java.util.function.Predicate<ObjectEntry> invisible, java.util.function.Predicate<ObjectEntry> partyMember) {
        this.invisible = invisible;
        this.partyMember = partyMember;
    }
    private final ObjectRendering objects;
    private final float unitScale;
    private final float dim;
    private final Batch batch;
    private final Rectangle viewBounds;
    private final Rectangle worldView = new Rectangle();
    private final int spriteMargin;
    private final WorldVisibility visibility;
    private boolean hasObserver;
    private int observerX, observerY, observerLift;
    private IndexedSurface indexedSurface;
    private List<ObjectEntry> drawnObjects = Collections.emptyList();
    private ObjectEntry draggedObject;
    private WorldWeather weather;
    private int minute;
    private double seconds;
    private final int[] colors = new int[256];
    private Pixmap mapPixels;
    private java.nio.IntBuffer rgba;
    private Texture mapTexture;

    void setAtmosphere(WorldWeather weather, int minute, double seconds) {
        this.weather = weather;
        this.minute = minute;
        this.seconds = seconds;
    }

    boolean isObserverInside() {
        return visibility.getCutoffLift() < 31;
    }

    boolean isObserverInDungeon() {
        return visibility.getDungeonLift() > 0;
    }

    void setDraggedObject(ObjectEntry object) {
        draggedObject = object;
    }
    private final Map<Frame, ResolvedSprite> resolvedSprites = new IdentityHashMap<>();

    private static class ResolvedSprite {

        final Pixmap pixels;
        final TextureRegion region;

        ResolvedSprite(Frame frame) {
            pixels = new Pixmap(frame.width, frame.height, Pixmap.Format.RGBA8888);
            region = new TextureRegion(new Texture(pixels));
        }
    }

    public U7MapRenderer(GameData game, float unitScale) {
        this(game, unitScale, new SpriteBatch());
    }

    U7MapRenderer(GameData game, float unitScale, Batch batch) {
        this.game = game;
        this.objects = new ObjectRendering(game.records);
        this.unitScale = unitScale;
        this.dim = TILE_DIM * unitScale;
        this.viewBounds = new Rectangle();
        this.batch = batch;
        this.visibility = new WorldVisibility(new WorldCollision(game.regions, game.records));
        int reach = TILE_DIM;
        for (ShapeRecord record : game.records) {
            if (record != null && record.frames != null) {
                for (Frame frame : record.frames) {
                    reach = Math.max(reach, Math.max(Math.max(Math.abs(frame.xleft), Math.abs(frame.xright)),
                            Math.max(Math.abs(frame.yabove), Math.abs(frame.ybelow))));
                }
            }
        }
        // Lift can move sprites northwest by up to 15 * 4 original pixels.
        spriteMargin = (reach + 15 * TILE_DIM / 2 + TILE_DIM + 127) / 128;
    }

    @Override
    public void setView(OrthographicCamera camera) {
        setView(camera.combined,
                camera.position.x - camera.viewportWidth * camera.zoom / 2,
                camera.position.y - camera.viewportHeight * camera.zoom / 2,
                camera.viewportWidth * camera.zoom, camera.viewportHeight * camera.zoom);
    }

    @Override
    public void setView(Matrix4 projection, float x, float y, float width, float height) {
        batch.setProjectionMatrix(projection);
        viewBounds.set(x, y, width, height);
    }

    @Override
    public void render() {
        render(false);
    }

    private ObjectEntry selected, focused;

    void selectActors(ObjectEntry selected, ObjectEntry focused) {
        this.selected = selected;
        this.focused = focused;
    }

    Iterable<ObjectEntry> visibleObjects() {
        return drawnObjects;
    }

    private enum View { GAME, OVERVIEW, CRYSTAL_BALL }

    void render(boolean highlightItems) {
        renderWorld(View.GAME, highlightItems);
    }

    // Native map pixels are already top-down, before the frame and Scene2D overlays.
    Pixmap captureMap() {
        GameData.Palette palette = game.dayPalette();
        Pixmap image = new Pixmap(Math.round(worldView.width), Math.round(worldView.height), Pixmap.Format.RGBA8888);
        image.setBlending(Pixmap.Blending.None);
        int left = (int) Math.floor(worldView.x);
        int top = (int) Math.floor(worldView.y);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int wx = left + x, wy = top + y;
                int color = visibility.isMasked(wx, wy) ? 0x000000ff
                        : mapPixels != null ? mapPixels.getPixel(x, y) : palette.rgb(indexedSurface.pixelAt(wx, wy));
                image.drawPixel(x, y, color);
            }
        }
        return image;
    }

    void renderPeek() {
        renderWorld(View.OVERVIEW, false);
    }

    // Black Gate display_area paints the original 40 by 25 tiles, then overlays
    // SPRITES.VGA shape 10 using the same palette transforms as the map.
    Pixmap captureCrystalBall(int tileX, int tileY, Frame border) {
        int left = (tileX - 20) * TILE_DIM, top = (tileY - 12) * TILE_DIM;
        int width = 320, height = 200;
        viewBounds.set(left * unitScale, (MAP_TILE_HEIGHT * TILE_DIM - top - height) * unitScale,
                width * unitScale, height * unitScale);
        renderWorld(View.CRYSTAL_BALL, false);
        if (border != null) {
            indexedSurface.draw(border, left + (width - border.width) / 2,
                    top + (height - border.height) / 2, true);
        }
        return captureMap();
    }

    private void renderWorld(View view, boolean highlightItems) {
        boolean peek = view != View.GAME;
        boolean drawTextures = weather == null && view != View.CRYSTAL_BALL;
        try {
            beginRender();

            this.stateTime += Gdx.graphics.getDeltaTime() / 1;
            if (!peek && hasObserver) {
                visibility.update(observerX, observerY, observerLift);
            }

            worldView.set(viewBounds.x / unitScale,
                    MAP_TILE_HEIGHT * TILE_DIM - (viewBounds.y + viewBounds.height) / unitScale,
                    viewBounds.width / unitScale, viewBounds.height / unitScale);
            int surfaceWidth = (int) Math.ceil(worldView.width) + 2;
            int surfaceHeight = (int) Math.ceil(worldView.height) + 2;
            if (indexedSurface == null || indexedSurface.width != surfaceWidth || indexedSurface.height != surfaceHeight) {
                indexedSurface = new IndexedSurface(surfaceWidth, surfaceHeight, game.xforms);
            }
            indexedSurface.reset((int) Math.floor(worldView.x), (int) Math.floor(worldView.y));

            int layerWidth = MAP_TILE_WIDTH;
            int layerHeight = MAP_TILE_HEIGHT;

            int layerTileWidth = (int) (TILE_DIM * unitScale);
            int layerTileHeight = (int) (TILE_DIM * unitScale);

            int col1 = Math.max(0, (int) (viewBounds.x / layerTileWidth));
            int col2 = Math.min(layerWidth, (int) ((viewBounds.x + viewBounds.width + layerTileWidth) / layerTileWidth));
            int row1 = Math.max(0, (int) (viewBounds.y / layerTileHeight));
            int row2 = Math.min(layerHeight - 1, (int) ((viewBounds.y + viewBounds.height + layerTileHeight) / layerTileHeight));

            float y = row2 * layerTileHeight;
            float startX = col1 * layerTileWidth;

            for (int row = row2; row >= row1; row--) {

                float x = startX;
                for (int col = col1; col < col2; col++) {

                    int sx = col / 256;
                    int sy = row / 256;

                    int scx = (col - sx * 256) / 16;
                    int scy = (row - sy * 256) / 16;

                    int cx = (col - sx * 256) - (scx * 16);
                    int cy = (row - sy * 256) - (scy * 16);

                    Region region = game.regions[11 - sy][sx];
                    Chunk chunk = region.chunks[15 - scy][scx];
                    Shape shape = chunk.shapes[15 - cy][cx];
                    ShapeRecord rec = game.records.get(shape.shapeIndex);

                    if (!rec.isRawChunkBits() || rec.frames.length == 0) {
                        // Preserve the terrain fill beneath RLE sprites, using the adjacent tile.
                        Shape nearby = chunk.shapes[15 - cy][cx == 0 ? cx + 1 : cx - 1];
                        ShapeRecord ground = game.records.get(nearby.shapeIndex);
                        if (ground.isRawChunkBits() && ground.frames.length > 0) {
                            indexedSurface.draw(ground.frames[nearby.frameIndex], col * TILE_DIM,
                                    (MAP_TILE_HEIGHT - row - 1) * TILE_DIM, false);
                            if (drawTextures) {
                                batch.draw(ground.frames[nearby.frameIndex].texture, x, y, dim, dim);
                            }
                        }
                        x += layerTileWidth;
                        continue;
                    }

                    TextureRegion tr = rec.frames[shape.frameIndex].texture;
                    indexedSurface.draw(rec.frames[shape.frameIndex], col * TILE_DIM,
                            (MAP_TILE_HEIGHT - row - 1) * TILE_DIM, false);
                    if (drawTextures) {
                        batch.draw(tr, x, y, dim, dim);
                    }

                    x += layerTileWidth;
                }
                y -= layerTileHeight;
            }

            List<ObjectEntry> candidates = new ArrayList<>();
            int firstChunkX = Math.max(0, (int) Math.floor(worldView.x / 128) - spriteMargin);
            int lastChunkX = Math.min(191, (int) Math.floor((worldView.x + worldView.width) / 128) + spriteMargin);
            int firstChunkY = Math.max(0, (int) Math.floor(worldView.y / 128) - spriteMargin);
            int lastChunkY = Math.min(191, (int) Math.floor((worldView.y + worldView.height) / 128) + spriteMargin);
            for (int cy = firstChunkY; cy <= lastChunkY; cy++) {
                for (int cx = firstChunkX; cx <= lastChunkX; cx++) {
                    Region region = game.regions[cy / 16][cx / 16];
                    if (region != null && region.chunks[cy % 16][cx % 16] != null) {
                        candidates.addAll(region.chunks[cy % 16][cx % 16].objects);
                    }
                }
            }
            if (view == View.OVERVIEW) {
                candidates.removeIf(object -> Shapes.isRoofOrMountain(object.shapeIndex));
            }
            candidates.removeIf(o -> o.npc != null && invisible.test(o) && !partyMember.test(o));
            int cutoff = view == View.CRYSTAL_BALL ? 4 : peek ? WorldVisibility.NO_CUTOFF : visibility.getCutoffLift();
            drawnObjects = objects.orderObjects(candidates, stateTime, worldView, cutoff);
            drawnObjects.removeIf(object -> object == draggedObject || object.owner != null);
            for (ObjectEntry object : drawnObjects) {
                drawObject(object, highlightItems, drawTextures);
            }
            if (weather != null) {
                drawAtmosphere(peek);
            }
            if (!peek) {
                drawDungeonMask(worldView);
            }

        } finally {
            endRender();
        }

    }

    // Resolve the already composited map once, after all translucent XFORMs.
    private void drawAtmosphere(boolean peek) {
        int width = indexedSurface.width, height = indexedSurface.height;
        if (mapPixels == null || mapPixels.getWidth() != width || mapPixels.getHeight() != height) {
            disposeMap();
            mapPixels = new Pixmap(width, height, Pixmap.Format.RGBA8888);
            rgba = mapPixels.getPixels().order(java.nio.ByteOrder.BIG_ENDIAN).asIntBuffer();
            mapTexture = new Texture(width, height, Pixmap.Format.RGBA8888);
        }
        int lights = 0;
        for (ObjectEntry item : drawnObjects) {
            if (Math.abs(ActorMotion.x(item) - observerX) > 8
                    || Math.abs(ActorMotion.y(item) - observerY) > 8) {
                continue;
            }
            if (game.records.get(item.shapeIndex).isLightSource()) {
                lights++;
            }
            if (item.npc != null) {
                for (ObjectEntry held : item.contents) {
                    if (Inventory.inHand(held) && game.records.get(held.shapeIndex).isLightSource()) {
                        lights++;
                    }
                }
            }
        }
        boolean dungeon = !peek && visibility.getDungeonLift() > 0;
        boolean inside = !peek && (isObserverInside() || dungeon);
        weather.colors(game.palettes, colors, minute, seconds, dungeon, inside, lights);
        indexedSurface.writeColors(colors, rgba);
        weather.draw(mapPixels, seconds, inside);
        mapTexture.draw(mapPixels, 0, 0);
        batch.draw(mapTexture, (float) Math.floor(worldView.x) * unitScale,
                (MAP_TILE_HEIGHT * TILE_DIM - (float) Math.floor(worldView.y) - height) * unitScale,
                width * unitScale, height * unitScale);
    }

    private void disposeMap() {
        if (mapTexture != null) {
            mapTexture.dispose();
        }
        if (mapPixels != null) {
            mapPixels.dispose();
        }
    }

    private void drawObject(ObjectEntry e, boolean highlightItems, boolean drawTextures) {

        ShapeRecord rec = game.records.get(e.shapeIndex);

        if (Shapes.isEditorMarker(e.shapeIndex)) {
            return;
        }

        if (rec.frames.length == 0) {
            return;
        }

        Chunk chunk = e.currentChunk;

        Frame frame = objects.frameFor(e, stateTime);
        TextureRegion tr = frame.texture;

        int lift = TILE_DIM * e.tz / 2;
        int hotspotX = (chunk.sx * 256 + chunk.cx * 16 + e.tx + 1) * TILE_DIM - 1 - lift;
        int hotspotY = (chunk.sy * 256 + chunk.cy * 16 + e.ty + 1) * TILE_DIM - 1 - lift;
        float rx = (hotspotX - frame.xleft) * unitScale;
        float ry = (MAP_TILE_HEIGHT * TILE_DIM - hotspotY - frame.ybelow - 1) * unitScale;

        int worldX = hotspotX - frame.xleft;
        int worldY = hotspotY - frame.yabove;
        boolean veiled = e.npc != null && invisible.test(e);
        indexedSurface.draw(frame, worldX, worldY, rec.isTranslucent(),
                highlightItems && Inventory.movable(e, rec), e == focused ? 0xff4030ff : e == selected ? 0x37acffff : 0, veiled);
        if (!drawTextures) {
            return;
        }
        if (veiled || rec.isTranslucent() && frame.hasTranslucentPixels()) {
            ResolvedSprite resolved = resolvedSprites.computeIfAbsent(frame, ResolvedSprite::new);
            batch.flush();
            indexedSurface.copySpriteColors(frame, worldX, worldY, game.dayPalette(),
                    resolved.pixels.getPixels());
            resolved.region.getTexture().draw(resolved.pixels, 0, 0);
            tr = resolved.region;
        }

        batch.draw(tr, rx, ry, frame.width * unitScale, frame.height * unitScale);
    }

    public ObjectEntry pickObject(float worldX, float worldY) {
        drawnObjects.removeIf(object -> object == draggedObject || object.owner != null);
        return visibility.isMasked(worldX, worldY) ? null
                : objects.pickObject(drawnObjects, worldX, worldY, stateTime);
    }

    public void setObserver(int tileX, int tileY, int lift) {
        observerX = tileX;
        observerY = tileY;
        observerLift = lift;
        hasObserver = true;
    }

    private void drawDungeonMask(Rectangle worldView) {
        List<Rectangle> spans = visibility.maskedSpans(worldView);
        if (spans.isEmpty()) {
            return;
        }
        float previousColor = batch.getPackedColor();
        batch.setColor(0, 0, 0, 1);
        for (Rectangle span : spans) {
            batch.draw(game.whitePixel(), span.x * unitScale,
                    (MAP_TILE_HEIGHT * TILE_DIM - span.y - span.height) * unitScale,
                    span.width * unitScale, span.height * unitScale);
        }
        batch.setPackedColor(previousColor);
    }

    @Override
    public void render(int[] layers) {

    }

    protected void beginRender() {
        batch.begin();
    }

    protected void endRender() {
        batch.end();
    }

    @Override
    public void dispose() {
        disposeMap();
        batch.dispose();
        for (ResolvedSprite sprite : resolvedSprites.values()) {
            sprite.region.getTexture().dispose();
            sprite.pixels.dispose();
        }
        resolvedSprites.clear();
    }

}
