package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.GameData.Region;
import ultima7.Shapes.ShapeClass;

public final class NpcLoader {

    private static final int HEADER_SIZE = 117;

    private NpcLoader() {
    }

    public static List<Npc> loadInitial(Path initgame, List<ShapeRecord> records) throws IOException {
        byte[] roster = GameDataLoader.requiredFile(GameDataLoader.readInitialFiles(initgame), "NPC.DAT");
        return read(ByteBuffer.wrap(roster), records);
    }

    static List<Npc> read(ByteBuffer input, List<ShapeRecord> records) {
        ByteBuffer data = input.slice().order(ByteOrder.LITTLE_ENDIAN);
        require(data, 4);
        int count = word(data, 0) + word(data, 2);
        data.position(4);
        if (count > data.remaining() / HEADER_SIZE) {
            throw new IllegalArgumentException("Truncated NPC.DAT roster");
        }
        List<Npc> npcs = new ArrayList<>();
        for (int id = 0; id < count; id++) {
            require(data, HEADER_SIZE);
            int start = data.position();
            int packed = word(data, start + 2);
            int region = data.get(start + 6) & 255;
            int usecode = word(data, start + 8);
            boolean used = word(data, start + 14) != 0;
            int strength = data.get(start + 18) & 63;
            boolean dead = id != 0 && data.get(start + 10) < -(strength / 3);
            byte[] name = new byte[16];
            for (int n = 0; n < name.length; n++) {
                name[n] = data.get(start + 101 + n);
            }
            Npc npc = new Npc(id, name(name, 0, name.length), region % 12 * 256 + (data.get(start) & 255),
                    region / 12 * 256 + (data.get(start + 1) & 255), usecode >>> 12,
                    packed & 1023, packed >>> 10, used, dead, word(data, start + 16), data.get(start + 22) & 255);
            npc.usecode = id < 256 ? 0x400 + id : ((usecode & 4095) == 0x400 + id ? usecode & 4095 : -1);
            npc.met = id == 0 || (data.get(start + 28) & 1) != 0;
            npc.attackMode = data.get(start + 23) & 15;
            npc.properties[0] = strength;
            npc.properties[1] = data.get(start + 19) & 255;
            npc.properties[2] = data.get(start + 20) & 31;
            npc.properties[3] = data.get(start + 10);
            npc.properties[4] = data.get(start + 21) & 127;
            npc.properties[6] = id == 0 ? data.get(start + 27) & 31 : 0;
            npc.properties[5] = Math.min(npc.properties[6], data.get(start + 28) & 31);
            npc.properties[7] = data.get(start + 36) & 255;
            npc.properties[8] = data.getInt(start + 32);
            npc.properties[9] = 18;
            npcs.add(npc);
            boolean inventory = word(data, start + 4) != 0 && used;
            data.position(start + HEADER_SIZE);
            if (inventory) {
                npc.inventory.addAll(readInventory(data, records, 0));
            }
        }
        if (data.hasRemaining()) {
            throw new IllegalArgumentException("Unexpected trailing bytes in original NPC.DAT: " + data.remaining());
        }
        return Collections.unmodifiableList(npcs);
    }

    static List<ObjectEntry> readInventory(ByteBuffer data, List<ShapeRecord> records, int depth) {
        if (depth > 64) {
            throw new IllegalArgumentException("NPC inventory nesting exceeds 64 containers");
        }
        List<ObjectEntry> items = new ArrayList<>();
        int slot = -1;
        while (data.hasRemaining()) {
            int length = data.get() & 255;
            if (length == 0 || length == 1) {
                return items;
            }
            if (length == 2) {
                require(data, 2);
                slot = (short) (word(data, data.position()));
                data.position(data.position() + 2);
                continue;
            }
            if (length != 6 && length != 10 && length != 12 && length != 13 && length != 18) {
                throw new IllegalArgumentException("Unsupported original NPC inventory entry length " + length);
            }
            require(data, length);
            int start = data.position();
            int shape = word(data, start + 2) & 1023;
            ObjectEntry item = new ObjectEntry();
            item.shapeIndex = shape;
            if (length == 18 && shape == Spellbook.SHAPE) item.spellbook = Spellbook.read(data, start);
            item.frameIndex = (data.get(start + 3) & 255) >>> 2;
            item.tx = data.get(start) & 255;
            item.ty = data.get(start + 1) & 255;
            item.inventorySlot = slot;
            slot = -1;
            item.quality = length == 6 || length == 10 ? data.get(start + 5) & 255
                    : length == 18 ? 0 : data.get(start + 7) & 255;
            item.tz = (data.get(start + (length == 6 || length == 10 ? 4 : length == 13 ? 10 : 9)) & 255) >>> 4;
            if (length == 12 && shape == 330) item.readStone(word(data, start + 4), data.get(start + 6) & 255, item.quality);
            items.add(item);
            ShapeClass shapeClass = shape < records.size() ? records.get(shape).getShapeClass() : ShapeClass.UNKNOWN;
            boolean contents = (length == 12 || length == 13) && word(data, start + 4) != 0
                    && shapeClass != ShapeClass.HATCHABLE && shapeClass != ShapeClass.VIRTUE_STONE && shapeClass != ShapeClass.BARGE;
            data.position(start + length);
            if (contents) {
                item.contents.addAll(readInventory(data, records, depth + 1));
                for (ObjectEntry child : item.contents) child.owner = item;
            }
        }
        throw new IllegalArgumentException("Unterminated NPC inventory");
    }

    private static void require(ByteBuffer data, int bytes) {
        if (data.remaining() < bytes) {
            throw new IllegalArgumentException("Truncated NPC.DAT at byte " + data.position());
        }
    }

    private static int word(ByteBuffer data, int offset) {
        return data.getShort(offset) & 65535;
    }

    private static String name(byte[] bytes, int offset, int length) {
        int end = offset;
        while (end < offset + length && bytes[end] != 0) {
            end++;
        }
        return new String(bytes, offset, end - offset, StandardCharsets.ISO_8859_1);
    }

    /**
     * Place each active actor once in the same chunk lists as scenery and
     * objects.
     */
    public static int populate(Region[][] world, List<ShapeRecord> records, List<Npc> npcs) {
        for (Region[] row : world) {
            if (row == null) {
                continue;
            }
            for (Region region : row) {
                if (region == null) {
                    continue;
                }
                for (Chunk[] chunks : region.chunks) {
                    for (Chunk chunk : chunks) {
                        if (chunk != null) {
                            chunk.objects.removeIf(object -> object.npc != null);
                        }
                    }
                }
            }
        }
        int placed = 0;
        for (Npc npc : npcs) {
            if (!npc.used || npc.dead) {
                continue;
            }
            if (npc.x < 0 || npc.y < 0 || npc.x >= GameData.MAP_TILE_WIDTH || npc.y >= GameData.MAP_TILE_HEIGHT) {
                throw new IllegalArgumentException("NPC " + npc.id + " is outside Britannia");
            }
            Region region = world[npc.y / 256][npc.x / 256];
            if (region == null) {
                continue; // Also permits partial worlds in scene tests.
            }
            Chunk chunk = region.chunks[npc.y / 16 % 16][npc.x / 16 % 16];
            if (chunk == null) {
                continue;
            }
            ShapeRecord shape = records.get(npc.shape);
            if (shape.frames.length == 0) {
                throw new IllegalArgumentException("NPC " + npc.id + " has an empty shape");
            }
            ObjectEntry object = new ObjectEntry();
            object.tx = npc.x % 16;
            object.ty = npc.y % 16;
            object.tz = npc.lift;
            object.shapeIndex = npc.shape;
            object.frameIndex = npc.frame;
            object.frame = shape.frame(npc.frame);
            object.npc = npc;
            object.contents.addAll(npc.inventory);
            for (ObjectEntry item : object.contents) item.owner = object;
            object.currentChunk = chunk;
            Equipment.initialize(object, records);
            chunk.objects.add(object);
            placed++;
        }
        return placed;
    }

    public static final class Npc {

        public final int id, x, y, lift, shape, frame, status, schedule;
        public final String name;
        public final boolean used, dead;
        ObjectEntry spawnEgg;

        boolean generated() {
            return spawnEgg != null || id >= MonsterSpawner.FIRST_ID;
        }
        int usecode = -1;
        boolean met;
        final int[] properties = new int[12];
        int attackMode;
        boolean autoAid, guarded;
        final List<ObjectEntry> inventory = new ArrayList<>();

        Npc(int id, String name, int x, int y, int lift, int shape, int frame,
                boolean used, boolean dead, int status, int schedule) {
            this.id = id;
            this.name = name;
            this.x = x;
            this.y = y;
            this.lift = lift;
            this.shape = shape;
            this.frame = frame;
            this.used = used;
            this.dead = dead;
            this.status = status;
            this.schedule = schedule;
        }
    }
}
