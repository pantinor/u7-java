package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class NpcSchedules {

    static final class Entry {

        final int period, type, x, y, lift;

        Entry(int period, int type, int x, int y, int lift) {
            this.period = period;
            this.type = type;
            this.x = x;
            this.y = y;
            this.lift = lift;
        }
    }

    private final List<List<Entry>> npcs;

    private NpcSchedules(List<List<Entry>> npcs) {
        this.npcs = npcs;
    }

    static NpcSchedules load(Path path) throws IOException {
        return read(Files.readAllBytes(path));
    }

    static NpcSchedules read(byte[] bytes) {
        if (bytes.length < 4) {
            throw new IllegalArgumentException("Truncated SCHEDULE.DAT header");
        }
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int count = data.getInt();
        if (count < 1 || count > 4096 || 4L + count * 2 > bytes.length) {
            throw new IllegalArgumentException("Invalid original SCHEDULE.DAT NPC count");
        }
        int[] offsets = new int[count];
        for (int i = 0; i < count; i++) {
            offsets[i] = data.getShort() & 65535;
            if (i == 0 && offsets[i] != 0 || i > 0 && offsets[i] < offsets[i - 1]) {
                throw new IllegalArgumentException("Invalid SCHEDULE.DAT offsets");
            }
        }
        if (data.remaining() != offsets[count - 1] * 4) {
            throw new IllegalArgumentException("Truncated or trailing SCHEDULE.DAT entries");
        }
        List<List<Entry>> npcs = new ArrayList<>();
        npcs.add(Collections.emptyList()); // The Avatar has no daily timetable.
        for (int id = 1; id < count; id++) {
            List<Entry> entries = new ArrayList<>();
            boolean[] times = new boolean[8];
            for (int n = offsets[id - 1]; n < offsets[id]; n++) {
                int packed = data.get() & 255, x = data.get() & 255, y = data.get() & 255;
                int region = data.get() & 255;
                if (region >= 144 || times[packed & 7]) {
                    throw new IllegalArgumentException("Invalid NPC schedule entry");
                }
                times[packed & 7] = true;
                entries.add(new Entry(packed & 7, packed >>> 3, region % 12 * 256 + x, region / 12 * 256 + y, 0));
            }
            npcs.add(Collections.unmodifiableList(entries));
        }
        return new NpcSchedules(Collections.unmodifiableList(npcs));
    }

    List<Entry> entries(int npc) {
        return npc >= 0 && npc < npcs.size() ? npcs.get(npc) : Collections.emptyList();
    }

    Entry at(int npc, int period) {
        Entry result = null;
        int best = 8;
        for (Entry entry : entries(npc)) {
            int age = Math.floorMod(period - entry.period, 8);
            if (age < best) {
                result = entry;
                best = age;
            }
        }
        return result;
    }
}
