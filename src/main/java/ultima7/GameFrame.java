package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;

/** The two frames share a baseline. All trim is outside the playable map. */
final class GameFrame {
    static final Color GOLD = new Color(0xffd679ff);
    static final Color BRASS = new Color(0xb18a50ff);
    static final Color TEXT = new Color(0xf4ebdaff);
    static final Color PANEL = new Color(0x262522ff);
    private static final Color BACKGROUND = new Color(0x191817ff);
    private static final Color SHADOW = new Color(0x0e0d0cff);
    private static final Color EDGE = new Color(0x685032ff);
    private static final Color BEVEL = new Color(0x3c3730ff);
    private final Texture pixel;

    GameFrame(Texture pixel) {
        this.pixel = pixel;
    }

    static Rectangle panelBounds(float width, float height, int mapX, int mapY, int mapSize) {
        float x = mapX + mapSize + 30;
        return new Rectangle(x, mapY, Math.max(0, width - mapX - x), Math.max(0, height - 64 - mapY));
    }

    static Label headingLabel(Skin skin, String title) {
        return new Label(title, new Label.LabelStyle(skin.getFont("medium24"), GOLD));
    }

    static Table heading(Skin skin, Label label) {
        Table row = new Table();
        row.setTouchable(Touchable.disabled);
        var line = skin.newDrawable("white", EDGE);
        var tip = skin.newDrawable("white", BRASS);
        row.add(new Image(line)).growX().height(1);
        row.add(new Image(tip)).size(5);
        row.add(label).padLeft(16).padRight(16);
        row.add(new Image(tip)).size(5);
        row.add(new Image(line)).growX().height(1);
        return row;
    }

    void draw(Batch batch, float width, float height, int mapX, int mapY, int size, Rectangle panel) {
        float saved = batch.getPackedColor();
        fill(batch, 0, 0, width, mapY, BACKGROUND);
        fill(batch, 0, mapY + size, width, height - mapY - size, BACKGROUND);
        fill(batch, 0, mapY, mapX, size, BACKGROUND);
        fill(batch, mapX + size, mapY, width - mapX - size, size, BACKGROUND);
        border(batch, mapX, mapY, size, size);
        if (panel.width > 0 && panel.height > 0) {
            fill(batch, panel.x, panel.y, panel.width, panel.height, PANEL);
            border(batch, panel.x, panel.y, panel.width, panel.height);
        }
        batch.setPackedColor(saved);
    }

    private void border(Batch batch, float x, float y, float w, float h) {
        stroke(batch, x, y, w, h, 8, EDGE);
        stroke(batch, x, y, w, h, 7, SHADOW);
        stroke(batch, x, y, w, h, 6, BEVEL);
        stroke(batch, x, y, w, h, 5, BEVEL);
        stroke(batch, x, y, w, h, 4, BRASS);
        stroke(batch, x, y, w, h, 3, EDGE);
        stroke(batch, x, y, w, h, 2, SHADOW);
        stroke(batch, x, y, w, h, 1, SHADOW);
        corner(batch, x - 5, y - 5, 1, 1);
        corner(batch, x + w + 4, y - 5, -1, 1);
        corner(batch, x - 5, y + h + 4, 1, -1);
        corner(batch, x + w + 4, y + h + 4, -1, -1);
    }

    private void corner(Batch batch, float x, float y, int dx, int dy) {
        fill(batch, dx > 0 ? x : x - 30, y, 31, 1, GOLD);
        fill(batch, x, dy > 0 ? y : y - 30, 1, 31, GOLD);
        fill(batch, x - 4, y - 4, 9, 9, SHADOW);
        fill(batch, x - 3, y - 3, 7, 7, BRASS);
        fill(batch, x - 2, y - 2, 5, 5, EDGE);
        fill(batch, x - 1, y - 1, 3, 3, GOLD);
    }

    private void stroke(Batch batch, float x, float y, float w, float h, int d, Color color) {
        fill(batch, x - d, y - d, w + 2 * d, 1, color);
        fill(batch, x - d, y + h + d - 1, w + 2 * d, 1, color);
        fill(batch, x - d, y - d, 1, h + 2 * d, color);
        fill(batch, x + w + d - 1, y - d, 1, h + 2 * d, color);
    }

    private void fill(Batch batch, float x, float y, float w, float h, Color color) {
        if (w > 0 && h > 0) {
            batch.setColor(color);
            batch.draw(pixel, x, y, w, h);
        }
    }
}
