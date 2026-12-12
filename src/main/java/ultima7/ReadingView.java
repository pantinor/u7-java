package ultima7;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;
import ultima7.GameData.Frame;
import ultima7.GameData.ShapeRecord;

final class ReadingView extends Group implements Disposable {

    private final Texture texture;
    private final Image dim, paper;
    private final Label left, right, position;
    private final Table controls = new Table();
    private final TextButton previous, next;
    private final List<String> pages;
    private final int columns, imageWidth, imageHeight, originX, originY;
    private final float pageX, pageY, pageWidth, pageHeight;
    private final Runnable closed;
    private int page;
    private boolean disposed;

    static boolean readable(GameData.ObjectEntry item) {
        return item != null && (item.shapeIndex == 642 || item.shapeIndex == 797 || SignText.readable(item));
    }

    ReadingView(GameData.Palette palette, Path gumps, Skin skin, boolean scroll, String text, Runnable closed) throws IOException {
        this.closed = closed;
        columns = scroll ? 1 : 2;
        pageX = scroll ? 51 : 35;
        pageY = scroll ? 31 : 8;
        pageWidth = scroll ? 142 : 125;
        pageHeight = scroll ? 118 : 130;
        List<byte[]> entries = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(gumps)).order(ByteOrder.LITTLE_ENDIAN));
        int shape = scroll ? 55 : 32;
        if (entries.size() <= shape || entries.get(shape) == null) {
            throw new IOException("Missing reading gump " + shape);
        }
        byte[] bytes = entries.get(shape);
        ShapeRecord record = new ShapeRecord(shape, 0, bytes.length, bytes);
        record.decodeFrames();
        if (record.frames.length == 0) {
            throw new IOException("Empty reading gump " + shape);
        }
        Frame frame = record.frames[0];
        imageWidth = frame.width;
        imageHeight = frame.height;
        originX = frame.xleft;
        originY = frame.yabove;
        try {
            for (int y = 0; y < imageHeight; y++) {
                for (int x = 0; x < imageWidth; x++) {
                    frame.bi.drawPixel(x, y, palette.rgb(frame.pixels.get(y * imageWidth + x) & 255));
                }
            }
            texture = new Texture(frame.bi);
        } finally {
            for (Frame f : record.frames) {
                f.bi.dispose();
            }
        }
        GlyphLayout measure = new GlyphLayout();
        pages = paginate(text, pageWidth * 3, Math.max(1, (int) (pageHeight * 3 / skin.getFont("font24").getLineHeight())),
                value -> {
                    measure.setText(skin.getFont("font24"), value);
                    return measure.width;
                });
        setName("reading-view");
        setTouchable(Touchable.enabled);
        dim = new Image(skin.getDrawable("dim"));
        dim.setTouchable(Touchable.disabled);
        addActor(dim);
        paper = new Image(texture);
        paper.setName("reading-paper");
        paper.setTouchable(Touchable.disabled);
        addActor(paper);
        Label.LabelStyle textStyle = new Label.LabelStyle(skin.getFont("font24"), new Color(0x302414ff));
        left = new Label("", textStyle);
        left.setName("reading-page-left");
        left.setAlignment(Align.topLeft);
        left.setTouchable(Touchable.disabled);
        addActor(left);
        right = new Label("", textStyle);
        right.setName("reading-page-right");
        right.setAlignment(Align.topLeft);
        right.setTouchable(Touchable.disabled);
        addActor(right);
        previous = button("Previous", "reading-previous", skin, this::previous);
        next = button("Next", "reading-next", skin, this::next);
        position = new Label("", skin);
        position.setAlignment(Align.center);
        controls.add(previous).width(88).height(36).padRight(8);
        controls.add(position).width(68);
        controls.add(next).width(88).height(36).padRight(8);
        controls.add(button("Close", "reading-close", skin, closed)).width(88).height(36);
        addActor(controls);
        addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent e, float x, float y) {
                if (!e.getTarget().isDescendantOf(controls)) {
                    next();
                }
            }
        });
        refresh();
    }

    private TextButton button(String text, String name, Skin skin, Runnable action) {
        TextButton b = new TextButton(text, skin);
        b.setName(name);
        b.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent e, Actor a) {
                action.run();
            }
        });
        return b;
    }

    int pageCount() {
        return pages.size();
    }

    int currentPage() {
        return page;
    }

    void previous() {
        if (page > 0) {
            page = Math.max(0, page - columns);
            refresh();
        }
    }

    void next() {
        if (page + columns < pages.size()) {
            page += columns;
            refresh();
        } else {
            closed.run();
        }
    }

    boolean keyDown(int key) {
        if (key == Input.Keys.ESCAPE) {
            closed.run();
        } else if (key == Input.Keys.LEFT || key == Input.Keys.PAGE_UP || key == Input.Keys.BACKSPACE) {
            previous();
        } else if (key == Input.Keys.RIGHT || key == Input.Keys.PAGE_DOWN || key == Input.Keys.ENTER || key == Input.Keys.SPACE) {
            next();
        }
        return true;
    }

    private void refresh() {
        left.setText(pages.get(page));
        right.setText(columns == 2 && page + 1 < pages.size() ? pages.get(page + 1) : "");
        right.setVisible(columns == 2);
        previous.setDisabled(page == 0);
        position.setText((page + 1) + (columns == 2 && page + 1 < pages.size() ? "-" + (page + 2) : "") + " / " + pages.size());
        next.setText(page + columns < pages.size() ? "Next" : "Done");
    }

    void fit(float width, float height) {
        setBounds(0, 0, width, height);
        dim.setBounds(0, 0, width, height);
        float scale = Math.min(3, Math.min(Math.max(1, width - 32) / imageWidth, Math.max(1, height - 86) / imageHeight));
        float x = (width - imageWidth * scale) / 2, y = (height - imageHeight * scale) / 2 + 22;
        paper.setBounds(x, y, imageWidth * scale, imageHeight * scale);
        left.setFontScale(scale / 3);
        right.setFontScale(scale / 3);
        left.setBounds(x + (originX + pageX) * scale, y + imageHeight * scale - (originY + pageY + pageHeight) * scale, pageWidth * scale, pageHeight * scale);
        right.setBounds(x + (originX + 173) * scale, left.getY(), pageWidth * scale, pageHeight * scale);
        controls.setBounds((width - 356) / 2, y - 46, 356, 36);
    }

    @Override
    public void dispose() {
        if (!disposed) {
            disposed = true;
            remove();
            texture.dispose();
        }
    }

    static List<String> paginate(String text, double width, int lines, ToDoubleFunction<String> measure) {
        if (width <= 0 || lines <= 0) {
            throw new IllegalArgumentException("Invalid reading page dimensions");
        }
        List<String> result = new ArrayList<>(), page = new ArrayList<>();
        String[] sections = text.replace('@', '"').replace("\r", "").replace('~', '\n').split("\\*", -1);
        for (int section = 0; section < sections.length; section++) {
            if (section == sections.length - 1 && section > 0 && sections[section].isEmpty()) {
                break;
            }
            for (String paragraph : sections[section].split("\n", -1)) {
                String line = "";
                for (String word : paragraph.trim().split("\\s+")) {
                    if (word.isEmpty()) {
                        continue;
                    }
                    String candidate = line.isEmpty() ? word : line + " " + word;
                    if (!line.isEmpty() && measure.applyAsDouble(candidate) > width) {
                        addLine(result, page, line, lines);
                        line = "";
                    }
                    while (measure.applyAsDouble(word) > width && word.length() > 1) {
                        int end = 1;
                        while (end < word.length() && measure.applyAsDouble(word.substring(0, end + 1)) <= width) {
                            end++;
                        }
                        addLine(result, page, word.substring(0, end), lines);
                        word = word.substring(end);
                    }
                    line = line.isEmpty() ? word : line + " " + word;
                }
                addLine(result, page, line, lines);
            }
            if (section < sections.length - 1 && !page.isEmpty()) {
                result.add(String.join("\n", page));
                page.clear();
            }
        }
        if (!page.isEmpty()) {
            result.add(String.join("\n", page));
        }
        if (result.isEmpty()) {
            result.add("");
        }
        return result;
    }

    private static void addLine(List<String> pages, List<String> page, String line, int lines) {
        page.add(line);
        if (page.size() == lines) {
            pages.add(String.join("\n", page));
            page.clear();
        }
    }
}
