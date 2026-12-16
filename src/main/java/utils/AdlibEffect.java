package utils;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Black Gate ADLIBSFX record renderer. Each effect gets one isolated OPL2
 * channel. Format reference: Kitrinx/Ultima7_Decomp, Black Gate
 * sound/drv/adlib.cpp.
 */
public final class AdlibEffect {

    public static final int RATE = 49716;
    private static final int TICKS = 60;
    private static final int PITCH = 0, LEVEL_A = 1, LEVEL_B = 2, FEEDBACK = 4,
            MULT_A = 5, MULT_B = 6, WAVE = 7;
    private final ByteBuffer data;
    private final Envelope[] parts = new Envelope[8];
    private final OPL3 chip = new OPL3();
    private final int[] registers = new int[256];

    private AdlibEffect(byte[] record) {
        data = ByteBuffer.wrap(record).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < parts.length; i++) {
            parts[i] = new Envelope(4 + 6 * i);
        }
        write(1, 0x20);
    }

    // Each parameter has a starting value and two offsets to (duration, delta) pairs.
    private final class Envelope {

        final int header;
        int value, flags, cursor, remaining, delta;

        Envelope(int header) {
            this.header = header;
            value = data.getChar(header);
        }

        void start(boolean release, int defaults) {
            flags = defaults;
            cursor = data.getChar(header + (release ? 4 : 2));
            next();
        }

        void next() {
            // Limit chains of jumps and immediate commands, including stationary loops.
            for (int i = 0; i < 10 && cursor >= 0 && cursor <= data.limit() - 4; i++) {
                remaining = data.getChar(cursor);
                delta = data.getShort(cursor + 2);
                if (remaining == 0) {
                    cursor += delta;
                    continue;
                }
                cursor += 4;
                if (remaining == 0xffff) {
                    value = delta & 0xffff;
                } else if (remaining == 0xfffe) {
                    flags = delta & 0xffff;
                } else {
                    return;
                }
            }
            remaining = Integer.MAX_VALUE;
            delta = 0;
        }

        void advance() {
            value = (value + delta) & 0xffff;
            if (--remaining == 0) {
                next();
            }
        }

        boolean fade() {
            if (value < 1024 || value + delta < 0) {
                value = 0;
                return true;
            }
            advance();
            return false;
        }
    }

    private void write(int address, int value) {
        value &= 255;
        if (registers[address] != value) {
            registers[address] = value;
            chip.write(0, address, value);
        }
    }

    private void start(boolean release) {
        for (int i = 0; i < parts.length; i++) {
            parts[i].start(release, i == PITCH ? 0x2800 : i == MULT_A || i == MULT_B ? 0x20 : 0);
        }
        // Short headers omit the four operator envelope words.
        for (int i = 0; i < 2; i++) {
            int adsr = data.getChar(6) == 52 ? 0xff0f : data.getChar((release ? 56 : 52) + 2 * i);
            write(0x60 + 3 * i, adsr >>> 8);
            write(0x80 + 3 * i, adsr);
        }
    }

    private void update() {
        for (int i = 0; i < 2; i++) {
            Envelope level = parts[LEVEL_A + i], multiplier = parts[MULT_A + i];
            write(0x40 + 3 * i, (63 - (level.value >>> 10)) | level.flags);
            write(0x20 + 3 * i, (multiplier.value >>> 12) | multiplier.flags);
            write(0xe0 + 3 * i, (parts[WAVE].value >>> (8 - 8 * i)) & 3);
        }
        Envelope feedback = parts[FEEDBACK], pitch = parts[PITCH];
        write(0xc0, ((feedback.value >>> 12) & 14) | (feedback.flags >>> 8));
        write(0xa0, pitch.value >>> 6);
        write(0xb0, (pitch.flags >>> 8) | (pitch.value >>> 14));
    }

    /**
     * Signed little-endian mono PCM. Long ambient loops are excluded from
     * one-shot playback.
     */
    public static byte[] render(byte[] record) {
        if (record == null || record.length < 60) {
            return null;
        }
        ByteBuffer header = ByteBuffer.wrap(record).order(ByteOrder.LITTLE_ENDIAN);
        int hold = header.getChar(2);
        if (header.getChar(0) != record.length || hold == 0 || hold > 10 * TICKS) {
            return null;
        }
        return new AdlibEffect(record).render(hold);
    }

    private byte[] render(int hold) {
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        int[] samples = new int[4 * (RATE / TICKS + 1)];
        start(false);
        // Bound malformed or non-terminating release scripts.
        for (int tick = 0; tick < hold + 3 * TICKS; tick++) {
            if (Thread.currentThread().isInterrupted()) {
                return null;
            }
            update();
            for (int i = 0; i < parts.length; i++) {
                if (i != LEVEL_A && i != LEVEL_B) {
                    parts[i].advance();
                }
            }
            if (tick < hold) {
                parts[LEVEL_A].advance();
                parts[LEVEL_B].advance();
                if (tick + 1 == hold) {
                    start(true);
                }
            } else {
                boolean quietA = parts[LEVEL_A].fade();
                boolean quietB = parts[LEVEL_B].fade();
                if (quietA && quietB) {
                    break;
                }
            }
            int frames = (tick + 1) * RATE / TICKS - tick * RATE / TICKS;
            chip.read(samples, frames);
            for (int i = 0; i < frames; i++) {
                // The emulator reserves headroom for 18 voices. We use one.
                int sample = Math.max(-32768, Math.min(32767, samples[i * 4] * 8));
                pcm.write(sample);
                pcm.write(sample >>> 8);
            }
        }
        return pcm.toByteArray();
    }
}
