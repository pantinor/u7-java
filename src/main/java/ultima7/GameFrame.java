package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.math.Rectangle;

final class GameFrame implements Disposable {

    private static final int BORDER = 18;
    private static final int RIGHT_MARGIN = 14;
    private static final int TOP_MARGIN = 46;
    private static final Color BACKGROUND = new Color(0xfcf5bdff);
    private static final Color OUTER_GOLD = new Color(0xeea000ff);
    private static final Color MIDDLE_GOLD = new Color(0xffd21aff);
    private static final Color INNER_GOLD = new Color(0xffe05aff);
    private final Texture pixel = Constants.getTexture(Color.WHITE, 1, 1);

    static Rectangle panelBounds(float width, float height, int mapX, int mapY, int mapSize) {
        float x = mapX + mapSize + BORDER - 6;
        float y = mapY - BORDER;
        return new Rectangle(x + BORDER, y + BORDER,
                Math.max(0, width - RIGHT_MARGIN - x - BORDER * 2),
                Math.max(0, height - TOP_MARGIN - y - BORDER * 2));
    }

    void draw(Batch batch, float width, float height, int mapX, int mapY, int mapSize) {
        float savedColor = batch.getPackedColor();
        try {

            fill(batch, 0, 0, width, mapY, BACKGROUND);
            fill(batch, 0, mapY + mapSize, width, height - mapY - mapSize, BACKGROUND);
            fill(batch, 0, mapY, mapX, mapSize, BACKGROUND);
            fill(batch, mapX + mapSize, mapY, width - mapX - mapSize, mapSize, BACKGROUND);

            border(batch, mapX - BORDER, mapY - BORDER, mapSize + BORDER * 2, mapSize + BORDER * 2);

            float panelX = mapX + mapSize + BORDER - 6;
            float panelY = mapY - BORDER;
            float panelWidth = width - RIGHT_MARGIN - panelX;
            float panelHeight = height - TOP_MARGIN - panelY;
            if (panelWidth > BORDER * 2 && panelHeight > BORDER * 2) {
                border(batch, panelX, panelY, panelWidth, panelHeight);
            }
        } finally {
            batch.setPackedColor(savedColor);
        }
    }

    private void border(Batch batch, float x, float y, float width, float height) {
        stroke(batch, x, y, width, height, OUTER_GOLD);
        stroke(batch, x + 6, y + 6, width - 12, height - 12, MIDDLE_GOLD);
        stroke(batch, x + 12, y + 12, width - 24, height - 24, INNER_GOLD);
    }

    private void stroke(Batch batch, float x, float y, float width, float height, Color color) {
        fill(batch, x, y, width, 6, color);
        fill(batch, x, y + height - 6, width, 6, color);
        fill(batch, x, y + 6, 6, height - 12, color);
        fill(batch, x + width - 6, y + 6, 6, height - 12, color);
    }

    private void fill(Batch batch, float x, float y, float width, float height, Color color) {
        if (width <= 0 || height <= 0) {
            return;
        }
        batch.setColor(color);
        batch.draw(pixel, x, y, width, height);
    }

    @Override
    public void dispose() {
        pixel.dispose();
    }
}
