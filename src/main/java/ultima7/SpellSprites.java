package ultima7;

import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.utils.Disposable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.Usecode.integer;

final class SpellSprites implements Disposable {

    private final GameData game;
    private List<byte[]> archive;
    private final Map<Integer, ShapeRecord> decoded = new HashMap<>();
    private final List<Effect> active = new ArrayList<>();

    SpellSprites(GameData game) {
        this.game = game;
    }

    private static final class Effect {

        ObjectEntry anchor;
        ShapeRecord sprite;
        int x, y, dx, dy, first, length;
        double start;
    }

    void start(ObjectEntry anchor, Object[] args, double now) {
        if (archive == null) {
            try {
                byte[] data = Files.readAllBytes(game.staticDir.resolve("SPRITES.VGA"));
                archive = GameDataLoader.readFlex(ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN));
            } catch (IOException e) {
                archive = List.of();
            }
        }
        int i = anchor == null ? 0 : 1;
        int id = integer(args[i++]);
        if (id < 0 || id >= archive.size() || archive.get(id) == null) {
            return;
        }
        Effect effect = new Effect();
        effect.sprite = decoded.computeIfAbsent(id, key -> {
            byte[] data = archive.get(key);
            ShapeRecord sprite = new ShapeRecord(key, 0, data.length, data);
            sprite.createTextures(game.dayPalette());
            return sprite;
        });
        effect.anchor = anchor;
        effect.x = integer(args[i++]);
        effect.y = integer(args[i++]);
        effect.dx = integer(args[i++]);
        effect.dy = integer(args[i++]);
        effect.first = integer(args[i++]);
        effect.length = integer(args[i]);
        effect.start = now;
        if (effect.sprite.frames.length > 0) {
            active.add(effect);
        }
    }

    void draw(Batch batch, double now, float originX, float originY, float scale, float left, float bottom, float size) {
        for (var iterator = active.iterator(); iterator.hasNext();) {
            Effect e = iterator.next();
            int tick = (int) (Math.max(0, now - e.start) * 10);
            int index = e.first + (e.length == -3 ? -tick : tick);
            var frames = e.sprite.frames;
            if (index < 0 || e.length == -1 && index >= frames.length || e.length >= 0 && tick > e.length) {
                iterator.remove();
                continue;
            }
            var f = frames[index % frames.length];
            ObjectEntry obj = e.anchor == null ? null : Inventory.outermost(e.anchor);
            float x = obj == null ? e.x : ActorMotion.x(obj) - e.x - obj.tz * .5f;
            float y = obj == null ? e.y : ActorMotion.y(obj) - e.y - obj.tz * .5f;
            float px = originX + ((x + 1) * GameData.TILE_DIM - 1 - f.xleft + tick * e.dx) * scale;
            float py = originY + ((GameData.MAP_TILE_HEIGHT - y - 1) * GameData.TILE_DIM - f.ybelow - tick * e.dy) * scale;
            float w = f.width * scale, h = f.height * scale;
            if (px >= left && py >= bottom && px + w <= left + size && py + h <= bottom + size) {
                batch.draw(f.texture, px, py, w, h);
            } else if (e.length == -2) {
                iterator.remove();
            }
        }
    }

    @Override
    public void dispose() {
        active.clear();
        decoded.values().forEach(ShapeRecord::dispose);
        decoded.clear();
        archive = null;
    }
}
