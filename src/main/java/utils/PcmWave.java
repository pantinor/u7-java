package utils;

import com.badlogic.gdx.files.FileHandle;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * In-memory mono 16-bit WAV for libGDX's existing sound loader.
 */
public final class PcmWave extends FileHandle {

    private final byte[] wave;

    public PcmWave(byte[] pcm, int rate) {
        super("effect.wav");
        ByteBuffer b = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(36 + pcm.length).putInt(0x45564157); // RIFF, WAVE
        b.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1); // fmt, PCM, mono
        b.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        b.putInt(0x61746164).putInt(pcm.length).put(pcm); // data
        wave = b.array();
    }

    @Override
    public InputStream read() {
        return new ByteArrayInputStream(wave);
    }

    @Override
    public long length() {
        return wave.length;
    }
}
