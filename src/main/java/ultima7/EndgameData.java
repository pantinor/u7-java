package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.ISO_8859_1;

/** Original Black Gate FORM/ENDG archive. No game data is bundled with the player. */
final class EndgameData {
    static final int WIDTH = 320, HEIGHT = 200;
    final List<Movie> movies = new ArrayList<>();
    final List<byte[]> voices = new ArrayList<>();
    final String[] cards;
    final List<String> credits;

    EndgameData(Path root) throws IOException {
        ByteBuffer file = ByteBuffer.wrap(Files.readAllBytes(root.resolve("ENDGAME.DAT")));
        try {
            if (file.getInt() != 0x464f524d || file.getInt() != file.limit() - 8 || file.getInt() != 0x454e4447)
                throw new IOException("Invalid ENDGAME.DAT header");
            while (file.hasRemaining()) {
                int type = file.getInt(), size = file.getInt();
                if (size < 8 || size > file.remaining()) throw new IOException("Invalid ENDG entry");
                int end = file.position() + size;
                file.position(file.position() + 8); // object name
                ByteBuffer part = file.slice().limit(size - 8).order(ByteOrder.LITTLE_ENDIAN);
                if (type == 0x464c4943) movies.add(new Movie(part));
                if (type == 0x564f4346) voices.add(Arrays.copyOfRange(file.array(), file.position(), end));
                file.position(end + (size & 1));
            }
            if (movies.size() != 3) throw new IOException("Incomplete ending");
        } catch (RuntimeException bad) {
            throw new IOException("Malformed ending animation", bad);
        }
        cards = cards(root.resolveSibling("ENDGAME.EXE"));
        List<byte[]> main = GameDataLoader.optionalFlex(root.resolve("MAINSHP.FLX"));
        credits = new ArrayList<>();
        if (main.size() > 14 && main.get(14) != null) {
            new String(main.get(14), ISO_8859_1).replace("\0", "").lines().forEach(line -> {
                if (!line.startsWith("\\P")) credits.add(line.replace("\\C", "").replace("\\L", "")
                        .replace("\\R", "").replace("#2", "(c)").replace('|', '\t'));
            });
        }
    }

    // Read only the display strings from the DOS executable. Some installs ship STATIC alone.
    private static String[] cards(Path exe) {
        List<String> lines = new ArrayList<>();
        try {
            var matches = Pattern.compile("%Y%J([^\\x00]+)").matcher(Files.readString(exe, ISO_8859_1));
            while (matches.find()) lines.add(matches.group(1).strip());
        } catch (IOException ignored) {
            // Use the short English version below.
        }
        if (lines.size() >= 35) {
            String[] result = new String[9];
            int[] starts = {0,1,2,3,4,10,19,25,31,35};
            for (int i = 0; i < result.length; i++)
                result[i] = String.join("\n", lines.subList(starts[i], starts[i+1]));
            return result;
        }
        return new String[]{"No! You must not!", "Damn you, Avatar! Damn you!",
                "The Black Gate is destroyed.", "The Guardian has been stopped.",
                "Avatar, you are trapped in Britannia.\nI can still reach other worlds.\nPerhaps Earth will be next!",
                "Britannia begins to recover.\nLord British outlaws the Fellowship\nand its branches are dismantled.",
                "You cannot go home, but you have\nsolved the murders and avenged\nSpark's father.",
                "The Guardian still threatens Earth.\nAnd where did Batlin escape to?",
                "The story continues on Serpent Isle..."};
    }

    static final class Movie {
        final int[] palette = new int[256];
        final byte[][] frames;
        final float seconds;

        Movie(ByteBuffer data) throws IOException {
            int count = data.getShort(6) & 65535;
            if (data.getShort(4) != (short) 0xaf11 || data.getShort(8) != WIDTH || data.getShort(10) != HEIGHT
                    || count < 1 || count > 256) throw new IOException("Unsupported FLI header");
            seconds = (data.getShort(16) & 65535) * .01f;
            if (seconds == 0) throw new IOException("Invalid FLI speed");
            frames = new byte[count][];
            data.position(128);
            byte[] pixels = new byte[WIDTH * HEIGHT];
            for (int i = 0; i < count; i++) {
                int end = data.position() + data.getInt();
                if (data.getShort() != (short) 0xf1fa) throw new IOException("Invalid FLI frame");
                int chunks = data.getShort() & 65535;
                data.position(data.position() + 8);
                for (int j = 0; j < chunks; j++) {
                    int next = data.position() + data.getInt();
                    switch (data.getShort()) {
                        case 11: // 6-bit VGA palette
                            int packets = data.getShort() & 65535, index = 0;
                            for (int k = 0; k < packets; k++) {
                                index += data.get() & 255;
                                int colors = data.get() & 255;
                                for (int n = colors == 0 ? 256 : colors; n > 0; n--)
                                    palette[index++] = (data.get() << 26) | (data.get() << 18) | (data.get() << 10) | 255;
                            }
                            break;
                        case 15: // BRUN key frame
                            for (int y = 0; y < HEIGHT; y++) {
                                data.get();
                                int p = y * WIDTH;
                                while (p < (y + 1) * WIDTH) p = run(data, pixels, p, data.get());
                            }
                            break;
                        case 12: // LC delta, with the opposite run sign
                            int first = data.getShort() & 65535, lines = data.getShort() & 65535;
                            for (int y = first; y < first + lines; y++) {
                                int p = y * WIDTH;
                                for (int n = data.get() & 255; n > 0; n--) {
                                    p += data.get() & 255;
                                    p = run(data, pixels, p, -data.get());
                                }
                            }
                            break;
                        default: throw new IOException("Unknown FLI chunk");
                    }
                    data.position(next);
                }
                frames[i] = pixels.clone();
                data.position(end);
            }
        }

        private static int run(ByteBuffer data, byte[] pixels, int start, int count) {
            if (count > 0) Arrays.fill(pixels, start, start + count, data.get());
            else data.get(pixels, start, -count);
            return start + Math.abs(count);
        }
    }
}
