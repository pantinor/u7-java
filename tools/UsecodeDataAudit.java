package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import ultima7.GameData.Chunk;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.Region;
import ultima7.GameData.ShapeRecord;

/** Read-only BG binding checks and focused VM probes. See docs/usecode-audit.md. */
public final class UsecodeDataAudit {
    private final Usecode code;
    private final byte[] flags;
    private final UsecodeWorld world;
    private final UsecodeScheduler scheduler;
    private final Map<Integer, List<ObjectEntry>> eggs = new TreeMap<>();

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected path to Black Gate STATIC");
        new UsecodeDataAudit(Path.of(args[0])).probe();
    }

    private UsecodeDataAudit(Path dir) throws IOException {
        code = new Usecode(dir.resolve("USECODE"));
        var files = GameDataLoader.readInitialFiles(dir.resolve("INITGAME.DAT"));
        flags = GameDataLoader.requiredFile(files, "FLAGINIT");
        var identity = new String(files.get("IDENTITY"), StandardCharsets.ISO_8859_1).trim();
        System.out.printf("%s, %d archive members, %d flags%n", identity, files.size(), flags.length);

        // Load metadata only. The loaders index frames but these probes require
        // neither pixels nor terrain. Don't run pathfinding or the render loop.
        List<ShapeRecord> records = new ArrayList<>();
        byte[] tfa = Files.readAllBytes(dir.resolve("TFA.DAT"));
        byte[] weights = Files.readAllBytes(dir.resolve("WGTVOL.DAT"));
        for (int i = 0; i < 1024; i++) {
            var shape = new ShapeRecord(i, 0, 0, new byte[0]);
            shape.frames = new Frame[64];
            shape.setShapeInfo(tfa);
            shape.weight = weights[i * 2] & 255;
            shape.volume = weights[i * 2 + 1] & 255;
            records.add(shape);
        }
        Equipment.load(dir, records);
        var weapons = new TreeMap<Integer, Integer>();
        for (var shape : records) {
            if (shape.weaponUsecode != 0) weapons.put(shape.num, shape.weaponUsecode);
        }
        System.out.printf("%d weapon shapes, %d distinct functions%n", weapons.size(), new TreeSet<>(weapons.values()).size());
        weapons.forEach((shape, id) -> {
            if (!code.hasFunction(id)) System.out.printf("Unresolved weapon %d -> %04X%n", shape, id);
        });

        int voices = 0, triggers = 0;
        var shapes = new TreeSet<Integer>();
        var regions = new Region[12][12];
        for (int id = 0; id < 144; id++) {
            Region r = new Region(id);
            regions[id / 12][id % 12] = r;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    r.chunks[y][x] = new Chunk(id % 12, id / 12, x, y, 0, null);
                }
            }
            String suffix = String.format("%02X", id);
            GameDataLoader.readIRegObjects(records, r, buffer(files.get("U7IREG" + suffix)));
            GameDataLoader.readFixedObjects(records, r, buffer(Files.readAllBytes(dir.resolve("U7IFIX" + suffix))));
            for (var row : r.chunks) {
                for (var chunk : row) {
                    for (var item : chunk.objects) {
                        if (item.egg == null) shapes.add(item.shapeIndex);
                        else if (item.egg.type() == 4) voices++;
                        else if (item.egg.type() == 5) {
                            triggers++;
                            eggs.computeIfAbsent(item.egg.data2, key -> new ArrayList<>()).add(item);
                        }
                    }
                }
            }
        }
        System.out.printf("%d non-egg world shapes, %d matching functions%n", shapes.size(), shapes.stream().filter(code::hasFunction).count());
        System.out.printf("%d voice eggs, %d usecode eggs, %d distinct functions%n", voices, triggers, eggs.size());
        var roster = NpcLoader.read(buffer(files.get("NPC.DAT")), records);
        NpcLoader.populate(regions, records, roster);
        world = new UsecodeWorld(regions, records);
        var map = new WorldCollision(regions, records);
        scheduler = new UsecodeScheduler(code, flags, world, map, (o, s) -> {}, System.out::println);
        int explicit = 0, resolved = 0;
        var missing = new TreeMap<Integer, List<Integer>>();
        for (var actor : world.actors()) {
            int id = scheduler.functionFor(actor);
            if (actor.npc.usecode >= 0) explicit++;
            if (code.hasFunction(id)) resolved++;
            else missing.computeIfAbsent(id, key -> new ArrayList<>()).add(actor.npc.id);
        }
        System.out.printf("%d roster slots, %d placed, %d NPC-specific bindings, %d resolved including shapes%n",
                roster.size(), world.actors().size(), explicit, resolved);
        missing.forEach((id, npcs) -> System.out.printf("No function %04X for NPCs %s%n", id, npcs));

        var gates = new Moongates(regions, map, flags);
        System.out.printf("%d travel gates%n", gates.getGates().size());
        eggs.forEach((id, items) -> {
            if (!code.hasFunction(id)) System.out.printf("Unresolved egg function %04X%n", id);
            for (var o : items) {
                if ((o.shapeIndex == 776 || o.shapeIndex == 777) && gates.destinationFor(o) == null) {
                    System.out.printf("Script gate %04X quality %d at %d,%d,%d%n",
                            id, o.quality, ActorMotion.x(o), ActorMotion.y(o), o.tz);
                }
            }
        });
        for (var gate : gates.getGates()) {
            if (gate.quality != 7) continue;
            byte[] changed = flags.clone();
            var test = new Moongates(regions, map, changed);
            String before = test.destinationFor(gate).name;
            changed[Moongates.SPIRITUALITY_ACTIVE] ^= 1;
            System.out.printf("Flag 0134 before, toggled, rebuilt: %s, %s, %s%n", before,
                    test.destinationFor(gate).name, new Moongates(regions, map, changed).destinationFor(gate).name);
        }
        checkGateRouting(records);
        int enabled = 0;
        for (int i = 0; i < SpellCatalog.NAMES.length; i++) {
            int id = SpellCatalog.BASE + i;
            if (code.hasFunction(id) && SpellCatalog.supported(i)) enabled++;
            else System.out.printf("Spell %04X %s, present=%s, allowed=%s%n",
                    id, SpellCatalog.NAMES[i], code.hasFunction(id), SpellCatalog.supported(i));
        }
        System.out.printf("%d of %d spellbook entries enabled%n", enabled, SpellCatalog.NAMES.length);
    }

    // Isolate the installed pads from neighbouring triggers. Feed a single footprint
    // crossing to EggActivation and check which handlers queue a call, without ticking it.
    private void checkGateRouting(List<ShapeRecord> records) {
        int scripted = 0, travel = 0;
        for (var group : eggs.values()) for (var gate : group) {
            if (gate.shapeIndex != 776 && gate.shapeIndex != 777) continue;
            Region[][] area = new Region[12][12];
            area[0][0] = new Region(0);
            Chunk chunk = new Chunk(0, 0, 0, 0, 0, null);
            area[0][0].chunks[0][0] = chunk;
            ObjectEntry pad = new ObjectEntry(), walker = new ObjectEntry();
            pad.currentChunk = walker.currentChunk = chunk;
            pad.shapeIndex = gate.shapeIndex;
            pad.frameIndex = gate.frameIndex;
            pad.egg = gate.egg;
            pad.tx = pad.ty = walker.tx = walker.ty = 8;
            chunk.objects.add(pad);
            new EggActivation(new WorldCollision(area, records), scheduler, scheduler.creatures)
                    .update(walker, true, 12, false);
            boolean hatched = (pad.egg.typeWord & EggActivation.HATCHED) != 0;
            if (hatched == Moongates.isTravelGate(gate)) {
                throw new IllegalStateException("Wrong gate routing at " + ActorMotion.x(gate) + "," + ActorMotion.y(gate));
            }
            if (hatched) scripted++;
            else travel++;
        }
        System.out.printf("Crossing checks: %d scripted pads, %d reserved for direct travel%n", scripted, travel);
    }

    private static ByteBuffer buffer(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private Usecode.Session run(int id, ObjectEntry caller, int event, byte[] initial) {
        var session = code.start(id, caller, event, initial.clone(), world);
        System.out.printf("%04X event %d -> %s%n", id, event, status(session));
        return session;
    }

    private static String status(Usecode.Session session) {
        return session.error() == null ? session.waiting().name() : session.error();
    }

    private void probe() {
        // Direct VM entry bypasses movement, trigger criteria and the UI.
        for (int id : new int[]{0x608, 0x6dc}) {
            var egg = eggs.get(id).get(0);
            System.out.printf("Egg at %d,%d,%d ", ActorMotion.x(egg), ActorMotion.y(egg), egg.tz);
            var event = run(id, egg, Usecode.EGG_PROXIMITY, flags);
            for (int page = 0; page < 64 && event.waiting() == Usecode.Wait.TEXT; page++) event.advance();
            System.out.printf("After text: %s, outcome=%s%n", status(event), world.outcome);
        }
        var avatar = world.actor(-356);
        run(0x60e, avatar, Usecode.WEAPON, flags);
        run(0x687, avatar, Usecode.INTERNAL, flags);
        var inventory = world.inventoryFor(avatar);
        run(0x302, inventory.create(770, 0, 0), Usecode.DOUBLE_CLICK, flags);
        run(0x2d9, inventory.create(729, 1, 0), Usecode.DOUBLE_CLICK, flags);
        // Isolate the victory branch from nearby actors and beams.
        var wand = run(0x303, inventory.create(771, 0, 0), Usecode.DOUBLE_CLICK, flags);
        if (wand.selectTarget(ItemInteraction.target(inventory.create(305, 0, 0)))) {
            System.out.println("Wand with synthetic gate target -> " + status(wand) + ", outcome=" + world.outcome);
        }
        var lines = new ArrayList<List<String>>();
        int[] conditions = {0x1d4, 0x157, 0x8e};
        for (int i = 0; i < conditions.length; i++) {
            int id = 0x6d7 + i;
            byte[] changed = flags.clone();
            changed[conditions[i]] = 1;
            var s = run(id, eggs.get(id).get(0), Usecode.EGG_PROXIMITY, changed);
            if (!s.transcript().isEmpty()) lines.add(s.transcript());
        }
        System.out.printf("Speech first responses: %d nonempty, %d distinct%n", lines.size(), lines.stream().distinct().count());

        var ring = inventory.create(298, 0, 0);
        ring.owner = avatar;
        avatar.contents.add(ring);
        String error = inventory.ready(ring, Equipment.Slot.FINGER);
        if (error != null) throw new IllegalStateException(error);
        System.out.println("Regeneration scheduled after equipping ring: " + scheduler.scheduled(ring));
        run(298, ring, 5, flags);
        System.out.println("Scheduled after explicit event 5: " + scheduler.scheduled(ring));
        inventory.unready(ring);
        System.out.println("Scheduled after removing ring: " + scheduler.scheduled(ring));
        run(298, ring, 6, flags);
        System.out.println("Scheduled after explicit event 6: " + scheduler.scheduled(ring));
    }
}
