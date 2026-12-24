package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Disposable;

final class AreaPeek implements Disposable {

    static final int KEY = Keys.P;
    static final int ZOOM_OUT = 4;
    private static final float REFRESH_SECONDS = 0.25f;
    private final GameData game;
    private final int imageSize;
    private final float normalScale;
    private final OrthographicCamera camera = new OrthographicCamera();
    private final Color batchColor = new Color();
    private U7MapRenderer renderer;
    private FrameBuffer buffer;
    private TextureRegion image;
    private Texture crystalBall;
    private boolean visible;
    private float spellSeconds;
    private boolean refresh;
    private int[] remote;
    private float elapsed;
    private int lastX, lastY, lastLift;

    AreaPeek(GameData game, int imageSize, float normalScale) {
        this.game = game;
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
        if (!viewingCrystalBall()) dismiss();
        return true;
    }

    boolean isVisible() {
        return visible || viewingCrystalBall();
    }

    boolean viewingCrystalBall() {
        return crystalBall != null;
    }

    void showCrystalBall(int[] tile, GameData.Frame border) {
        dismiss();
        Pixmap scene = renderer().captureCrystalBall(tile[0], tile[1], border);
        try {
            crystalBall = new Texture(scene);
        } finally {
            scene.dispose();
        }
    }

    private U7MapRenderer renderer() {
        if (renderer == null) renderer = new U7MapRenderer(game, normalScale / ZOOM_OUT);
        return renderer;
    }

    void showFor(float seconds) {
        spellSeconds = seconds;
        keyDown(KEY);
    }

    void showArea(int[] tile) {
        remote = tile;
        refresh = true;
        showFor(8);
    }

    void dismiss() {
        if (crystalBall != null) {
            crystalBall.dispose();
            crystalBall = null;
        }
        remote = null;
        spellSeconds = 0;
        visible = false;
    }

    void checkHeld(boolean keyPressed) {
        if (visible && !keyPressed && spellSeconds <= 0) {
            dismiss();
        }
    }

    Rectangle worldBounds(int tileX, int tileY, int lift) {
        float extent = imageSize / normalScale * ZOOM_OUT;
        float offset = lift * GameData.TILE_DIM / 2f;
        return new Rectangle((tileX + 0.5f) * GameData.TILE_DIM - offset - extent / 2,
                (tileY + 0.5f) * GameData.TILE_DIM - offset - extent / 2, extent, extent);
    }

    Rectangle popupBounds(float width, float height) {
        float size = Math.max(1, Math.min(imageSize, Math.min(width - 48, height - 100)));
        return new Rectangle((width - size) / 2, (height - size) / 2 - 8, size, size);
    }

    void render(Batch batch, float width, float height, float delta, int x, int y, int lift) {
        if (viewingCrystalBall()) {
            float fit = Math.min(width / crystalBall.getWidth(), height / crystalBall.getHeight());
            float scale = fit >= 1 ? (float) Math.floor(fit) : fit;
            float w = crystalBall.getWidth() * scale, h = crystalBall.getHeight() * scale;
            batchColor.set(batch.getColor());
            batch.begin();
            try {
                solid(batch, 0, 0, width, height, 0, 0, 0, 1);
                batch.setColor(Color.WHITE);
                batch.draw(crystalBall, (width - w) / 2, (height - h) / 2, w, h);
            } finally {
                batch.end();
                batch.setColor(batchColor);
            }
            return;
        }
        if (!visible) {
            return;
        }
        if (buffer == null) {
            buffer = new FrameBuffer(Pixmap.Format.RGBA8888, imageSize, imageSize, false);
            buffer.getColorBufferTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            image = new TextureRegion(buffer.getColorBufferTexture());
            image.flip(false, true);
        }
        if (remote != null) {
            x = remote[0];
            y = remote[1];
            lift = remote[2];
        }
        spellSeconds = Math.max(0, spellSeconds - delta);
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
        batch.begin();
        try {
            solid(batch, 0, 0, width, height, 0, 0, 0, 0.65f);
            solid(batch, bounds.x - 6, bounds.y - 18, bounds.width + 24, bounds.height + 56, 0, 0, 0, 0.8f);
            solid(batch, bounds.x - 12, bounds.y - 12, bounds.width + 24, bounds.height + 56, 0.65f, 0.5f, 0.27f, 1);
            solid(batch, bounds.x - 10, bounds.y - 10, bounds.width + 20, bounds.height + 52, 0.09f, 0.08f, 0.06f, 1);
            batch.setColor(Color.WHITE);
            batch.draw(image, bounds.x, bounds.y, bounds.width, bounds.height);
        } finally {
            batch.end();
            batch.setColor(batchColor);
        }
    }

    private void capture(int x, int y, int lift) {
        Rectangle world = worldBounds(x, y, lift);
        float scale = normalScale / ZOOM_OUT;
        camera.setToOrtho(false, imageSize, imageSize);
        camera.position.set((world.x + world.width / 2) * scale,
                (GameData.MAP_TILE_HEIGHT * GameData.TILE_DIM - world.y - world.height / 2) * scale, 0);
        camera.update();
        buffer.begin();
        try {
            Gdx.gl.glClearColor(0, 0, 0, 1);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            renderer().setView(camera);
            renderer.renderPeek();
        } finally {
            buffer.end();
        }
    }

    private void solid(Batch batch, float x, float y, float width, float height, float r, float g, float b, float a) {
        batch.setColor(r, g, b, a);
        batch.draw(game.whitePixel(), x, y, width, height);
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
    }
}
