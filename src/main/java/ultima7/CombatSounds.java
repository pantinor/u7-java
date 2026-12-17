package ultima7;

import com.badlogic.gdx.Audio;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Sound;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import utils.AdlibEffect;
import utils.PcmWave;

final class CombatSounds implements AutoCloseable {

    static final int SWING = 2, HIT = 4, BLOCK = 5, SPECIAL_HIT = 37;

    private final Map<Integer, Sound> sounds = new HashMap<>();
    private final Audio audio;
    private final List<byte[]> bank;

    CombatSounds(GameData game, Audio audio) {
        this.audio = audio;
        bank = audio == null ? List.of() : loadBank(game.staticDir);
        if (bank.isEmpty()) {
            return;
        }
        // Warm up during screen load so synthesis never delays a strike.
        var ids = new HashSet<>(List.of(SWING, HIT, BLOCK, SPECIAL_HIT));
        for (GameData.ShapeRecord shape : game.records) {
            if (shape == null) {
                continue;
            }
            ids.add(shape.attackSound);
            if (shape.monster != null) {
                ids.add(shape.monster.attackSound);
            }
        }
        for (int id : ids) load(id);
    }

    private Sound load(int id) {
        if (id < 0 || id >= bank.size() || bank.get(id) == null) return null;
        return sounds.computeIfAbsent(id, key -> {
            byte[] pcm = AdlibEffect.render(bank.get(key));
            return pcm == null ? null : audio.newSound(new PcmWave(pcm, AdlibEffect.RATE));
        });
    }

    static List<byte[]> loadBank(Path directory) {
        Path file = directory.resolve("ADLIBSFX.DAT");
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length < 128) {
                return List.of();
            }
            return GameDataLoader.readFlex(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN));
        } catch (IOException | IllegalArgumentException ex) {
            if (Gdx.app != null) {
                Gdx.app.error("CombatSounds", "Cannot load " + file, ex);
            }
            return List.of();
        }
    }

    void play(int effect, float volume) {
        if (volume <= 0) return;
        Sound sound = load(effect);
        if (sound != null) {
            sound.play(volume);
        }
    }

    @Override
    public void close() {
        for (Sound sound : sounds.values()) {
            sound.dispose();
        }
        sounds.clear();
    }
}
