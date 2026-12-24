package ultima7;

import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;
import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.*;
import ultima7.GameData.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class SaveGame {

    static final Path DIRECTORY = Path.of("saves");
    static final int SLOTS = 10;

    static Path slot(int n) {
        if (n < 0 || n >= SLOTS) {
            throw new IllegalArgumentException("Unknown save slot");
        }
        return DIRECTORY.resolve(n == 0 ? "quicksave.u7save" : String.format(Locale.ROOT, "save%03d.u7save", n));
    }

    static final class Metadata {

        int formatVersion, minutes, partySize;
        String game, name, savedAt, location;
    }

    static final class Activity {

        int floorX, floorY, floorZ;
        int actor, type, x, y, z, phase, patrol, direction, furniture, station, retries;
        boolean active, travel, talked;
        double due;
    }

    static final class ActorState {

        int object, spawnEgg, body, attackMode, oppressor;
        boolean autoAid, guarded;
        int[] aim;
        Integer alignment, schedule;
        double wakeAt;
        StatusEffects.Timers effects;
        int[] properties;
    }

    static final class World {

        int nextId, count, initialMinutes, lastCreated, sailor;
        double seconds, stoppedSeconds, scriptOffset;
        int speechTrack = -1, cameraActor;
        int lightUntil, weather, weatherUntil, weatherX = -1, weatherY = -1;
        ArrayList<int[]> barges = new ArrayList<>();
        ArrayList<Activity> activities = new ArrayList<>();
        ArrayList<ActorState> actors = new ArrayList<>();
        ArrayList<long[]> timers = new ArrayList<>();
    }

    static final class Value {

        int number, reference;
        String text;
        ArrayList<Value> items;

        static Value of(Object value, BitSet visited) {
            Value v = new Value();
            if (value instanceof ObjectEntry) {
                if (!visited.get(((ObjectEntry) value).objectId)) {
                    return null;
                }
                v.reference = id((ObjectEntry) value, visited);
            } else if (value instanceof String) {
                v.text = (String) value;
            } else if (value instanceof List) {
                v.items = new ArrayList<>();
                for (Object child : (List<?>) value) {
                    Value operand = of(child, visited);
                    if (operand == null) {
                        return null;
                    }
                    v.items.add(operand);
                }
            } else if (value instanceof Number) {
                v.number = ((Number) value).intValue();
            } else {
                throw new IllegalArgumentException("Unsupported script operand");
            }
            return v;
        }

        Object resolve(SaveGame save) {
            if (reference != 0) {
                return save.object(reference);
            }
            if (text != null) {
                return text;
            }
            if (items == null) {
                return number;
            }
            List<Object> values = new ArrayList<>();
            for (Value item : items) {
                values.add(item.resolve(save));
            }
            return values;
        }
    }

    static final class Task {
        String origin;

        int target, ip;
        double due;
        boolean protectedScript;
        Value commands;
    }

    static final class Scripts {

        double nextProximity;
        int cursor, loopingEgg, torch, displaced;
        ArrayList<Task> tasks = new ArrayList<>();
        ArrayList<int[]> encounters = new ArrayList<>();
        ArrayList<int[]> events = new ArrayList<>(), positions = new ArrayList<>();
    }

    Metadata metadata = new Metadata();
    World world = new World();
    Scripts scripts = new Scripts();
    private byte[] objects, flags, picture;
    private ObjectEntry[] index;
    private static final int LIMIT = 4_000_000;

    static int id(ObjectEntry object, BitSet visited) {
        if (object == null) {
            return 0;
        }
        require(object.objectId > 0 && visited.get(object.objectId), "Unplaced object reference");
        return object.objectId;
    }

    ObjectEntry object(int id) {
        if (id == 0) {
            return null;
        }
        require(id > 0 && id < index.length && index[id] != null, "Missing saved object " + id);
        return index[id];
    }

    static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }

    static SaveGame capture(GameData game, UsecodeWorld state, NpcSimulation simulation,
            UsecodeScheduler scheduler, String name, byte[] screenshot) throws IOException {
        SaveGame save = new SaveGame();
        Metadata m = save.metadata;
        m.formatVersion = 2;
        m.game = "BLACK_GATE";
        m.name = name;
        m.savedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        m.minutes = simulation.gameMinutes();
        m.partySize = state.partyMembers().size();
        ObjectEntry avatar = state.actor(-356);
        m.location = "Britannia  (" + ActorMotion.x(avatar) + ", " + ActorMotion.y(avatar) + ")";
        save.picture = screenshot;
        save.flags = game.flags.clone();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        BitSet visited = new BitSet();
        for (Region[] row : game.regions) {
            for (Region region : row) {
                if (region == null) {
                    continue;
                }
                for (Chunk[] chunks : region.chunks) {
                    for (Chunk chunk : chunks) {
                        if (chunk == null) {
                            continue;
                        }
                        for (ObjectEntry entry : chunk.objects) {
                            save.writeObject(out, game, state, entry, 0, visited, 0);
                        }
                    }
                }
            }
        }
        save.objects = bytes.toByteArray();
        save.world.nextId = game.nextObjectId;
        state.capture(save.world, visited);
        simulation.capture(save.world, visited);
        scheduler.capture(save.scripts, visited);
        return save;
    }

    private void writeObject(DataOutputStream out, GameData game, UsecodeWorld state, ObjectEntry o,
            int owner, BitSet visited, int depth) throws IOException {
        require(depth <= 64, "Inventory too deep");
        if (o.objectId == 0) {
            o.objectId = game.nextObjectId++;
        }
        require(o.objectId < LIMIT && !visited.get(o.objectId), "Duplicate or cyclic object");
        visited.set(o.objectId);
        world.count++;
        out.writeInt(o.objectId);
        out.writeInt(owner);
        out.writeInt(o.npc == null ? -1 : o.npc.id);
        out.writeInt(owner == 0 ? ActorMotion.x(o) : o.tx);
        out.writeInt(owner == 0 ? ActorMotion.y(o) : o.ty);
        out.writeInt(o.tz);
        out.writeInt(o.shapeIndex);
        out.writeInt(o.npc == null ? o.frameIndex : state.persistentFrame(o));
        // Virtue stones use their entire quality slot for a packed map location.
        out.writeInt(o.shapeIndex == 330 ? o.stoneDestination : o.quality);
        if (o.shapeIndex == Shapes.BARGE && o.bargeWidth > 0 && o.bargeHeight > 0) {
            world.barges.add(new int[]{o.objectId, o.bargeWidth, o.bargeHeight});
        }
        out.writeInt(o.inventorySlot);
        if (o.shapeIndex == Spellbook.SHAPE) {
            Spellbook book = o.spellbook == null ? new Spellbook() : o.spellbook;
            out.write(book.circles);
            out.writeByte(book.bookmark);
        }
        out.writeLong(state.rawFlags(o));
        out.writeByte((o.fixed ? 1 : 0) | (o.flat ? 2 : 0) | (o.hidden ? 4 : 0) | (o.egg != null ? 8 : 0)
                | (o.defeated ? 16 : 0) | (o.corpse ? 32 : 0));
        if (o.egg != null) {
            out.writeInt(o.egg.typeWord);
            out.writeInt(o.egg.probability);
            out.writeInt(o.egg.data1);
            out.writeInt(o.egg.data2);
        }
        for (ObjectEntry child : o.contents) {
            writeObject(out, game, state, child, o.objectId, visited, depth + 1);
        }
    }

    private final IdentityHashMap<ObjectEntry, Long> objectFlags = new IdentityHashMap<>();

    void populate(GameData game) throws IOException {
        require(flags.length == game.flags.length, "Wrong game flags");
        System.arraycopy(flags, 0, game.flags, 0, flags.length);
        require(world.nextId > world.count && world.nextId <= LIMIT && world.count > 0, "Invalid object count");
        index = new ObjectEntry[world.nextId];
        game.nextObjectId = world.nextId;
        Map<Integer, Integer> creatures = new HashMap<>();
        BitSet creatureIds = new BitSet();
        Map<Integer, NpcLoader.Npc> roster = new HashMap<>();
        for (NpcLoader.Npc npc : game.npcs) {
            npc.inventory.clear();
            if (npc.used && !npc.dead) {
                roster.put(npc.id, npc);
            }
        }
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(objects));
        for (int i = 0; i < world.count; i++) {
            ObjectEntry o = new ObjectEntry();
            int id = input.readInt(), owner = input.readInt(), npc = input.readInt();
            require(id > 0 && id < index.length && index[id] == null, "Invalid object ID");
            o.objectId = id;
            int x = input.readInt(), y = input.readInt();
            o.tz = input.readInt();
            o.shapeIndex = input.readInt();
            o.frameIndex = input.readInt();
            o.quality = input.readInt();
            if (o.shapeIndex == 330) {
                o.stoneDestination = (o.quality & (1 << 28)) != 0 ? o.quality : 0;
                o.quality = 0;
            }
            o.inventorySlot = input.readInt();
            if (o.shapeIndex == Spellbook.SHAPE) {
                o.spellbook = new Spellbook();
                input.readFully(o.spellbook.circles);
                o.spellbook.bookmark = input.readByte();
                require(o.spellbook.bookmark >= -1 && o.spellbook.bookmark < 72, "Invalid spell bookmark");
            }
            long bits = input.readLong();
            if (bits != 0 || npc >= 0) {
                objectFlags.put(o, bits);
            }
            int traits = input.readUnsignedByte();
            o.fixed = (traits & 1) != 0;
            o.flat = (traits & 2) != 0;
            o.hidden = (traits & 4) != 0;
            o.defeated = (traits & 16) != 0;
            o.corpse = (traits & 32) != 0;
            require(!o.defeated || npc >= 0 && o.hidden, "Invalid defeated actor");
            require(!o.corpse || npc < 0, "Invalid corpse");
            if ((traits & 8) != 0) {
                o.egg = new EggData(input.readInt(), input.readInt(), input.readInt(), input.readInt());
            }
            require(o.shapeIndex >= 0 && o.shapeIndex < game.records.size() && o.frameIndex >= 0
                    && o.frameIndex < 256 && o.tz >= 0 && o.tz <= 255, "Invalid object shape or lift");
            ShapeRecord shape = game.records.get(o.shapeIndex);
            if (npc >= MonsterSpawner.FIRST_ID) {
                require(npc < 32768 && owner == 0 && !creatureIds.get(npc), "Invalid creature ID");
                creatureIds.set(npc);
                creatures.put(id, npc);
            } else if (npc >= 0) {
                o.npc = roster.remove(npc);
                require(o.npc != null && owner == 0, "Invalid NPC");
            }
            if (owner == 0) {
                require(x >= 0 && x < GameData.MAP_TILE_WIDTH && y >= 0 && y < GameData.MAP_TILE_HEIGHT, "Invalid tile");
                o.tx = x % 16;
                o.ty = y % 16;
                o.currentChunk = GameData.chunkAt(game.regions, x / 16, y / 16);
                o.currentChunk.objects.add(o);
                if (o.frameIndex < shape.frames.length || (o.frameIndex & 32) != 0 && (o.frameIndex & 31) < shape.frames.length) {
                    o.frame = shape.frame(o.frameIndex);
                } else {
                    o.frame = shape.frames[shape.frames.length - 1];
                }
            } else {
                o.tx = x;
                o.ty = y;
                o.owner = object(owner);
                int depth = 0;
                for (ObjectEntry parent = o.owner; parent != null; parent = parent.owner) {
                    require(++depth <= 64, "Inventory too deep");
                }
                o.owner.contents.add(o);
            }
            index[id] = o;
        }

        for (int[] dims : world.barges) {
            require(dims.length == 3 && dims[1] > 0 && dims[1] <= 255 && dims[2] > 0 && dims[2] <= 255,
                    "Invalid barge dimensions");
            ObjectEntry barge = object(dims[0]);
            require(barge != null && barge.shapeIndex == Shapes.BARGE, "Invalid barge marker");
            barge.bargeWidth = dims[1];
            barge.bargeHeight = dims[2];
        }
        for (ActorState state : world.actors) {
            if (state.body != 0) {
                ObjectEntry deceased = object(state.object);
                deceased.body = object(state.body);
                require(deceased.defeated && deceased.body.corpse, "Invalid body reference");
            }
            if (state.spawnEgg == 0 && !creatures.containsKey(state.object)) {
                continue;
            }
            Integer id = creatures.remove(state.object);
            ObjectEntry actor = object(state.object), egg = object(state.spawnEgg);
            require(id != null && (state.spawnEgg == 0 || egg != null && egg.egg != null && egg.egg.type() == 1
                    && egg.currentChunk != null), "Invalid creature source");
            ShapeRecord source = game.records.get(actor.shapeIndex);
            require(source.isNpc() && source.monster != null, "Invalid creature shape");
            actor.npc = MonsterSpawner.actor(id, actor.shapeIndex, actor.frameIndex,
                    ActorMotion.x(actor), ActorMotion.y(actor), actor.tz, egg, source.monster);
            require(state.properties.length == actor.npc.properties.length, "Invalid creature attributes");
            System.arraycopy(state.properties, 0, actor.npc.properties, 0, state.properties.length);
        }
        require(input.read() == -1 && roster.isEmpty() && creatures.isEmpty(), "Incomplete world");
    }

    void restore(UsecodeWorld state, NpcSimulation simulation, UsecodeScheduler scheduler) {
        state.restore(this, objectFlags);
        simulation.restore(this);
        scheduler.restore(this, index);
    }

    private static Json json() {
        Json json = new Json(JsonWriter.OutputType.json);
        json.setTypeName(null);
        json.setUsePrototypes(false);
        return json;
    }

    private static void put(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length > limit(name)) {
            throw new IOException("Missing or oversized " + name);
        }
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    void write(Path path) throws IOException {
        Path directory = Files.createDirectories(path.toAbsolutePath().getParent());
        Path temp = Files.createTempFile(directory, "saving-", ".tmp");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                zip.setLevel(Deflater.BEST_SPEED);
                Json json = json();
                put(zip, "metadata.json", json.toJson(metadata).getBytes(UTF_8));
                put(zip, "game.json", json.toJson(world).getBytes(UTF_8));
                put(zip, "usecode.json", json.toJson(scripts).getBytes(UTF_8));
                put(zip, "objects.bin", objects);
                put(zip, "flags.bin", flags);
                if (picture != null) {
                    put(zip, "screenshot.png", picture);
                }
            }
            metadata(temp);
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static int limit(String name) {
        switch (name) {
            case "metadata.json":
                return 8192;
            case "objects.bin":
                return 200_000_000;
            case "usecode.json":
            case "game.json":
                return 8_000_000;
            default:
                return 1_000_000;
        }
    }

    private static byte[] bytes(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > limit(name)) {
            throw new IOException("Invalid " + name);
        }
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] data = in.readNBytes((int) entry.getSize() + 1);
            CRC32 crc = new CRC32();
            crc.update(data);
            if (data.length != entry.getSize() || crc.getValue() != entry.getCrc()) {
                throw new IOException("Damaged " + name);
            }
            return data;
        }
    }

    private static Metadata metadata(ZipFile zip) throws IOException {
        Metadata m = json().fromJson(Metadata.class, new String(bytes(zip, "metadata.json"), UTF_8));
        if (m.formatVersion != 2 || !"BLACK_GATE".equals(m.game) || m.name == null || m.name.length() > 64) {
            throw new IOException("Unsupported save format");
        }
        return m;
    }

    static Metadata metadata(Path path) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            return metadata(zip);
        }
    }

    static byte[] preview(Path path) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            return zip.getEntry("screenshot.png") == null ? null : bytes(zip, "screenshot.png");
        }
    }

    static SaveGame read(Path path) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            SaveGame save = new SaveGame();
            save.metadata = metadata(zip);
            Json json = json();
            save.world = json.fromJson(World.class, new String(bytes(zip, "game.json"), UTF_8));
            save.scripts = json.fromJson(Scripts.class, new String(bytes(zip, "usecode.json"), UTF_8));
            save.flags = bytes(zip, "flags.bin");
            save.objects = bytes(zip, "objects.bin");
            return save;
        } catch (RuntimeException ex) {
            throw new IOException("Invalid save data", ex);
        }
    }
}
