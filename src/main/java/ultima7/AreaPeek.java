package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Disposable;
import ultima7.Constants.Region;

final class AreaPeek implements Disposable {

    static final int KEY = Keys.P;
    static final int ZOOM_OUT = 4;
    private static final float REFRESH_SECONDS = 0.25f;
    private final Region[][] map;
    private final int imageSize;
    private final float normalScale;
    private final OrthographicCamera camera = new OrthographicCamera();
    private final Color batchColor = new Color();
    private final Color fontColor = new Color();
    private final GlyphLayout title = new GlyphLayout();
    private U7MapRenderer renderer;
    private FrameBuffer buffer;
    private TextureRegion image;
    private Texture pixel;
    private boolean visible;
    private boolean refresh;
    private float elapsed;
    private int lastX, lastY, lastLift;

    AreaPeek(Region[][] map, int imageSize, float normalScale) {
        this.map = map;
        this.imageSize = imageSize;
        this.normalScale = normalScale;
    }

    boolean keyDown(int keycode) {
        if (keycode != KEY) {
            return false;
        }
        if (!visible) {
            refresh = true;
        }
        visible = true;
        return true;
    }

    boolean keyUp(int keycode) {
        if (keycode != KEY) {
            return false;
        }
        dismiss();
        return true;
    }

    boolean isVisible() {
        return visible;
    }

    void dismiss() {
        visible = false;
    }

    void checkHeld(boolean keyPressed) {
        if (!keyPressed) {
            dismiss();
        }
    }

    Rectangle worldBounds(int tileX, int tileY, int lift) {
        float extent = imageSize / normalScale * ZOOM_OUT;
        float offset = lift * Constants.TILE_DIM / 2f;
        return new Rectangle((tileX + 0.5f) * Constants.TILE_DIM - offset - extent / 2,
                (tileY + 0.5f) * Constants.TILE_DIM - offset - extent / 2, extent, extent);
    }

    Rectangle popupBounds(float width, float height) {
        float size = Math.max(1, Math.min(imageSize, Math.min(width - 48, height - 100)));
        return new Rectangle((width - size) / 2, (height - size) / 2 - 8, size, size);
    }

    void render(Batch batch, BitmapFont font, float width, float height, float delta, int x, int y, int lift) {
        if (!visible) {
            return;
        }
        if (buffer == null) {
            buffer = new FrameBuffer(Pixmap.Format.RGBA8888, imageSize, imageSize, false);
            buffer.getColorBufferTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            image = new TextureRegion(buffer.getColorBufferTexture());
            image.flip(false, true);
            pixel = Constants.getTexture(Color.WHITE, 1, 1);
            renderer = new U7MapRenderer(map, normalScale / ZOOM_OUT);
        }
        elapsed += delta;
        if (refresh || elapsed >= REFRESH_SECONDS || lastX != x || lastY != y || lastLift != lift) {
            capture(x, y, lift);
            refresh = false;
            elapsed = 0;
            lastX = x;
            lastY = y;
            lastLift = lift;
        }

        Rectangle bounds = popupBounds(width, height);
        batchColor.set(batch.getColor());
        fontColor.set(font.getColor());
        batch.begin();
        try {
            solid(batch, 0, 0, width, height, 0, 0, 0, 0.65f);
            solid(batch, bounds.x - 6, bounds.y - 18, bounds.width + 24, bounds.height + 56, 0, 0, 0, 0.8f);
            solid(batch, bounds.x - 12, bounds.y - 12, bounds.width + 24, bounds.height + 56, 0.65f, 0.5f, 0.27f, 1);
            solid(batch, bounds.x - 10, bounds.y - 10, bounds.width + 20, bounds.height + 52, 0.09f, 0.08f, 0.06f, 1);
            batch.setColor(Color.WHITE);
            batch.draw(image, bounds.x, bounds.y, bounds.width, bounds.height);
            float cx = bounds.x + bounds.width / 2;
            float cy = bounds.y + bounds.height / 2;
            solid(batch, cx - 5, cy - 5, 10, 10, 1, 1, 1, 1);
            solid(batch, cx - 3, cy - 3, 6, 6, 0.9f, 0.1f, 0.05f, 1);
            //font.setColor(Color.WHITE);
            //title.setText(font, "AREA PEEK - 4x zoom out - release P to close");
            //batch.setColor(Color.WHITE);
            //font.draw(batch, title, bounds.x + (bounds.width - title.width) / 2, bounds.y + bounds.height + 28);
        } finally {
            batch.end();
            batch.setColor(batchColor);
            font.setColor(fontColor);
        }
    }

    private void capture(int x, int y, int lift) {
        Rectangle world = worldBounds(x, y, lift);
        float scale = normalScale / ZOOM_OUT;
        camera.setToOrtho(false, imageSize, imageSize);
        camera.position.set((world.x + world.width / 2) * scale,
                (Constants.MAP_TILE_HEIGHT * Constants.TILE_DIM - world.y - world.height / 2) * scale, 0);
        camera.update();
        buffer.begin();
        try {
            Gdx.gl.glClearColor(0, 0, 0, 1);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            renderer.setView(camera);
            renderer.setObserver(x, y, lift);
            renderer.render();
        } finally {
            buffer.end();
        }
    }

    private void solid(Batch batch, float x, float y, float width, float height, float r, float g, float b, float a) {
        batch.setColor(r, g, b, a);
        batch.draw(pixel, x, y, width, height);
    }

    @Override
    public void dispose() {
        dismiss();
        if (renderer != null) {
            renderer.dispose();
        }
        if (buffer != null) {
            buffer.dispose();
        }
        if (pixel != null) {
            pixel.dispose();
        }
    }
}
