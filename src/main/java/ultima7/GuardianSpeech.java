package ultima7;

import com.badlogic.gdx.Audio;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.utils.GdxRuntimeException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import utils.PcmWave;

final class GuardianSpeech implements AutoCloseable {
    private final Audio audio;
    private final List<byte[]> tracks;
    private Sound playing;

    GuardianSpeech(Path directory, Audio audio) {
        this(audio == null ? List.of() : GameDataLoader.optionalFlex(directory.resolve("U7SPEECH.SPC")), audio);
    }

    GuardianSpeech(List<byte[]> recordings, Audio audio) {
        this.audio = audio;
        tracks = audio == null ? List.of() : recordings;
    }

    void play(int track, float volume) {
        close();
        if (volume <= 0 || track < 0 || track >= tracks.size()) return;
        PcmWave wave = decode(tracks.get(track));
        if (wave == null) return;
        try {
            playing = audio.newSound(wave);
            playing.play(volume);
        } catch (GdxRuntimeException ex) {
            System.err.println("Cannot play speech track " + track + ": " + ex.getMessage());
        }
    }

    // The Black Gate speech archive uses one unsigned 8-bit mono VOC block per recording.
    static PcmWave decode(byte[] voc) {
        if (voc == null || voc.length < 33
                || !"Creative Voice File\u001a".equals(new String(voc, 0, 20, StandardCharsets.US_ASCII))) return null;
        // The original archive has a stray high byte in the header's data offset.
        int block = 26;
        int length = (voc[block + 1] & 255) | (voc[block + 2] & 255) << 8 | (voc[block + 3] & 255) << 16;
        if (voc[block] != 1 || voc[block + 5] != 0 || length <= 2 || length > voc.length - block - 4) return null;
        int rate = 1_000_000 / (256 - (voc[block + 4] & 255));
        byte[] pcm = new byte[(length - 2) * 2];
        for (int i = 0; i < length - 2; i++) {
            pcm[2 * i + 1] = (byte) (voc[block + 6 + i] ^ 0x80);
        }
        return new PcmWave(pcm, rate);
    }

    void pause() {
        if (playing != null) playing.pause();
    }

    void resume() {
        if (playing != null) playing.resume();
    }

    @Override
    public void close() {
        if (playing != null) {
            playing.dispose();
            playing = null;
        }
    }
}
