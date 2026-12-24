package ultima7;

import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static org.testng.Assert.*;

/** Opt-in branch probes, run with -Dtest=UsecodeScheduleAudit -Dultima7.traceUsecode=true. */
public class UsecodeScheduleAudit {
    private final GameData data = new GameData();
    private Usecode code;
    private byte[] initial;
    private NpcSchedules schedules;

    @BeforeClass public void load() throws Exception {
        Path root = Path.of(TestGameData.directory());
        GdxNativesLoader.load();
        code = new Usecode(root.resolve("USECODE"));
        initial = GameDataLoader.requiredFile(GameDataLoader.readInitialFiles(root.resolve("INITGAME.DAT")), "FLAGINIT");
        schedules = NpcSchedules.load(root.resolve("SCHEDULE.DAT"));
        byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
        byte[] weights = Files.readAllBytes(root.resolve("WGTVOL.DAT"));
        var shapes = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(root.resolve("SHAPES.VGA")))
                .order(ByteOrder.LITTLE_ENDIAN));
        for (int i = 0; i < shapes.size(); i++) {
            byte[] bytes = shapes.get(i) == null ? new byte[0] : shapes.get(i);
            ShapeRecord record = new ShapeRecord(i, 0, bytes.length, bytes);
            data.records.add(record);
            record.setShapeInfo(tfa);
            record.decodeFrames();
            record.weight = weights[i * 2] & 255;
        }
        Equipment.load(root, data.records);
        MonsterData.load(root.resolve("MONSTERS.DAT"), data.records);
    }

    @AfterMethod public void endScenario() {
        if (UsecodeTrace.ENABLED) System.err.println("UC scenario=");
    }

    @AfterClass public void dispose() {
        data.dispose();
    }

    // Isolate each interaction on a level floor with real shapes and an independent flag copy.
    private final class Scene {
        final CollisionTestWorld map = new CollisionTestWorld();
        final byte[] flags = initial.clone();
        final ObjectEntry avatar;
        final List<String> lines = new ArrayList<>();
        UsecodeWorld world;
        NpcSimulation sim;
        UsecodeScheduler scripts;
        Usecode.Session prompt;
        double now;
        int fizzles;

        Scene(String name) {
            if (UsecodeTrace.ENABLED) System.err.println("UC scenario=" + name);
            map.records.addAll(data.records.subList(1, data.records.size()));
            for (int x = 0; x < 96; x += 16) for (int y = 0; y < 96; y += 16) map.chunk(x, y);
            avatar = actor(0, 721, 40, 40);
            flags[0x3b] = 1;
        }

        ObjectEntry item(int shape, int frame, int x, int y) {
            ObjectEntry o = map.object(shape, x, y, 0);
            o.frameIndex = frame;
            o.frame = map.records.get(shape).frame(frame);
            return o;
        }

        ObjectEntry actor(int id, int shape, int x, int y) {
            ObjectEntry o = item(shape, 0, x, y);
            o.npc = new NpcLoader.Npc(id, "Actor", x, y, 0, shape, 0, true, false, 0, NpcSimulation.WAIT);
            o.npc.properties[0] = o.npc.properties[3] = 25;
            o.npc.usecode = id < 256 ? 0x400 + id : -1;
            return o;
        }

        void start() {
            world = new UsecodeWorld(map.regions, map.records);
            world.spriteEffect = (anchor, args) -> {
                if (args[0].equals(9)) fizzles++;
            };
            sim = new NpcSimulation(map.collision, schedules, world);
            scripts = new UsecodeScheduler(code, flags, world, map.collision, (o,s) -> prompt = s, line -> {
                if (line.contains("failed") || line.contains("(Usecode ") || line.startsWith("Missing egg")) fail(line);
                lines.add(line);
            });
        }

        ObjectEntry carry(int shape, int quality, int frame) {
            Inventory inv = world.inventoryFor(avatar);
            var item = inv.create(shape, quality, frame);
            assertTrue(inv.transfer(item, avatar));
            return item;
        }

        Usecode.Session run(int id, ObjectEntry caller, int event) {
            var session = code.start(id, caller, event, flags, world);
            OriginalConversationTest.settle(session);
            return session;
        }

        void ticks(int n) {
            for (int i = 0; i < n; i++) scripts.update(now += .11, 12);
        }
    }

    @Test public void spinWoolForPenumbra() {
        craft("Penumbra-wool", 653, 651, 654);
    }

    @Test public void penumbraPlaqueRecognizesDroppedInventoryStack() {
        Scene s = new Scene("Penumbra-plaque");
        var plaque = s.item(820, 0, 41, 40);
        plaque.quality = 8; // Lockpick clue.
        var egg = s.item(275, 7, 40, 41);
        egg.egg = new GameData.EggData(0x9665, 100, 0, 0x334);
        s.start();
        var inventory = s.world.inventoryFor(s.avatar);
        var picks = s.carry(627, 139, 7); // The saved stack of eleven.
        assertNull(inventory.drop(picks, s.map.collision, 42, 40, 0));
        s.ticks(1);
        assertEquals(plaque.quality, 9, "A drop one tile east should reveal the ring clue");
        assertEquals(inventory.quantity(picks), 11);
        assertNotNull(picks.currentChunk);
    }

    @Test public void weaveCloth() {
        craft("loom", 654, 261, 851);
    }

    private void craft(String name, int source, int tool, int product) {
        Scene s = new Scene(name);
        var material = s.item(source, 0, 41, 40);
        var machine = s.item(tool, 0, 43, 41);
        s.start();
        var use = s.scripts.interact(material);
        assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
        for (int i = 0; i < 60 && s.prompt == null; i++) s.sim.act(.11f);
        assertSame(material.owner, s.avatar, s.lines.toString());
        assertNotNull(s.prompt, "The pickup animation must lead to a target prompt");
        assertTrue(s.prompt.selectTarget(ItemInteraction.target(machine)));
        assertEquals(s.prompt.waiting(), Usecode.Wait.DONE, s.prompt.error());
        for (int i = 0; i < 80; i++) s.sim.act(.11f);
        assertNull(material.owner, s.lines.toString());
        var result = machine.currentChunk.objects.stream().filter(o -> o.shapeIndex == product).findFirst().orElseThrow();
        assertEquals(ActorMotion.x(result), 44);
        assertEquals(ActorMotion.y(result), 42);
    }

    @Test public void questTools() {
        Scene s = new Scene("wand-blackrock");
        var rock = s.item(914, 0, 42, 40);
        s.start();
        var wand = s.carry(771, 0, 0);
        var use = s.scripts.interact(wand);
        assertTrue(use.selectTarget(ItemInteraction.target(rock)));
        assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
        s.ticks(12);
        assertNull(rock.currentChunk);
        assertNull(s.world.outcome);

        for (int shape : new int[]{787, 788}) {
            s = new Scene("telekinesis-" + shape);
            var control = s.item(shape, 0, 42, 40);
            s.start();
            s.world.weaponHit(s.avatar, control, 0x656);
            s.ticks(10);
            assertNotEquals(control.frameIndex, 0);
        }
    }

    @Test public void dungeonEggs() {
        Scene s = new Scene("dungeon-eggs");
        var chair = s.item(873, 3, 42, 40);
        var egg = s.item(275, 0, 41, 41);
        s.start();
        s.run(0x6b6, egg, 3);
        s.ticks(6);
        assertEquals(chair.frameIndex, 0);
        s.run(0x6bd, egg, 3);
        s.ticks(40);
    }

    @Test public void recoverWithSleepingCompanion() {
        Scene s = new Scene("death");
        var companion = s.actor(1, 465, 42, 40);
        var awake = s.actor(2, 465, 44, 40);
        s.map.chunk(836, 1733);
        s.start();
        s.world.setFlag(awake, 6, true);
        s.world.setFlag(companion, 6, true);
        s.world.setFlag(companion, 1, true);
        s.flags[87] = 1;
        s.world.applyCombatDamage(s.avatar, 1000);
        s.ticks(40);
        assertEquals(ActorMotion.x(s.avatar), 836);
        assertEquals(ActorMotion.y(s.avatar), 1733);
    }

    @Test public void forgeAndTools() {
        for (int[] row : new int[][]{
                // function, event, caller shape, caller frame, nearby shape and frame if needed
                {338,7,338,0}, {435,7,435,0}, {701,7,701,0},
                {431,7,431,0}, {431,7,431,3},
                {623,7,991,0,668,13}, {623,7,991,0,668,8}, {623,7,991,0,668,10},
                {624,7,624,0,932,2}, {668,7,668,0}, {668,8,739,0}, {668,9,991,0}, {668,10,668,0}}) {
            Scene s = new Scene("tool-" + row[0] + "-" + row[1] + "-" + row[row.length - 1]);
            var target = s.item(row[2], row[3], 42, 40);
            if (row.length > 4) s.item(row[4], row[5], 41, 40);
            s.start();
            if (row[1] == 8 || row[1] == 9) s.carry(668, 0, 0);
            s.run(row[0], target, row[1]);
            s.ticks(30);
        }
    }

    @Test public void bucket() {
        for (int frame : new int[]{1, 2}) {
            Scene s = new Scene("bucket-actor-" + frame);
            var bucket = s.item(810, frame, 41, 40);
            var npc = s.actor(1, 465, 42, 40);
            s.start();
            s.run(810, bucket, 3);
            s.ticks(8);
            var full = s.carry(810, 0, frame);
            s.run(810, full, 3);
            s.ticks(8);
            s.run(810, npc, 4);
            s.ticks(20);
        }
        for (int[] row : new int[][]{{741,0},{739,5},{338,16},{435,0},{825,1},{658,0},{740,0},{740,6}}) {
            Scene s = new Scene("bucket-" + row[0] + "-" + row[1]);
            var target = s.item(row[0], row[1], 42, 40);
            s.start();
            if (row[0] == 740) {
                var bucket = s.carry(810, 0, 0);
                if (row[1] == 0) s.run(810, bucket, 9);
                else s.run(0x695, bucket, 2);
                s.ticks(40);
            } else {
                var bucket = s.carry(810, 0, 1);
                s.run(810, row[0] == 741 ? bucket : target, row[0] == 741 ? 7 : 8);
                s.ticks(30);
                if (row[0] == 741) {
                    assertEquals(bucket.frameIndex, 0);
                    assertEquals(target.frameIndex, 1);
                }
            }
        }
    }

    @Test public void games() {
        for (int shape : new int[]{725, 987, 992, 1013, 743, 809, 763}) {
            Scene s = new Scene("game-" + shape);
            var object = s.item(shape, 0, 42, 40);
            int x = 41;
            if (shape == 809 || shape == 763) {
                for (int id : shape == 809 ? new int[]{809,809,814,818} : new int[]{763,764,764,764,764})
                    s.item(id, 0, x++, 41);
            }
            s.start();
            s.run(shape, object, shape == 743 ? 7 : 1);
            s.ticks(45);
        }
    }

    @Test public void puppetShow() {
        Scene s = new Scene("Carrocio");
        var npc = s.actor(44, 465, 42, 40);
        s.item(503, 0, 41, 41);
        s.start();
        s.sim.setSchedule(npc, 7);
        var session = s.run(0x42c, npc, 1);
        choose(session, "job");
        choose(session, "see");
        s.ticks(17);
    }

    private void choose(Usecode.Session session, String option) {
        assertTrue(session.choices().contains(option), session.choices().toString());
        session.choose(option);
        OriginalConversationTest.settle(session);
    }

    @Test public void punishment() {
        Scene s = new Scene("punishment");
        var egg = s.item(275, 7, 41, 40);
        s.actor(23, 466, 42, 40);
        s.start();
        s.run(0x63e, egg, 3);
        s.ticks(8);
        assertNotNull(s.prompt);
        OriginalConversationTest.settle(s.prompt);
    }

    @Test public void britishAfterForge() {
        Scene s = new Scene("British");
        var lord = s.actor(23, 466, 42, 40);
        s.flags[780] = 1;
        s.flags[781] = s.flags[30] = 0;
        s.start();
        s.run(0x417, lord, 1);
        s.ticks(50);
    }

    @Test public void erethian() {
        Scene s = new Scene("Erethian");
        var mage = s.actor(256, 154, 42, 40);
        var egg = s.item(275, 0, 41, 40);
        s.start();
        assertTrue(s.world.inventoryFor(s.avatar).add(mage, 1, 797, 240, 4));
        s.run(0x9a, mage, 1);
        s.ticks(15);
        s.run(0x69a, mage, 2);
        s.ticks(15);
        s.flags[831] = s.flags[828] = 1;
        s.flags[750] = 0;
        s.run(0x6f8, egg, 2);
        s.ticks(15);
    }

    @Test public void forgeItems() {
        Scene s = new Scene("gem-mirror");
        var gem = s.item(760, 0, 41, 40);
        var mirror = s.item(848, 3, 42, 40);
        s.start();
        s.run(0x68f, gem, 2);
        s.ticks(15);
        s.carry(760, 0, 12);
        s.run(0x2f8, mirror, 7);
        s.ticks(15);
    }

    @Test public void swordPowers() {
        for (int shape : new int[]{466, 504, 465}) {
            Scene s = new Scene("sword-" + shape);
            var target = s.actor(shape == 466 ? 23 : 256, shape, 42, 40);
            s.flags[815] = s.flags[816] = s.flags[787] = 1;
            s.start();
            if (shape == 504) assertTrue(s.world.inventoryFor(s.avatar).add(target, 1, 797, 241, 4));
            var sword = s.carry(707, 0, 0);
            sword.inventorySlot = Equipment.Slot.HAND.id;
            var power = s.run(shape == 465 ? 0x6fc : 0x6f6, sword, 2);
            if (shape != 465) {
                choose(power, "powers");
                choose(power, "Death");
            }
            assertTrue(power.selectTarget(ItemInteraction.target(target)), power.waiting().toString());
            OriginalConversationTest.settle(power);
            s.ticks(35);
        }
    }

    @Test public void isleEncounters() {
        // Paired usecode and monster eggs from INITGAME. The lookup filters for frame zero.
        for (int[] row : new int[][]{{1,2308,16538}, {2,3847,19960}, {4,2820,17399},
                {8,3846,17399}, {9,3846,17399}}) {
            int quality = row[0];
            Scene s = new Scene("isle-egg-" + quality);
            var egg = s.item(275, 7, 42, 40);
            egg.quality = quality;
            var monster = s.item(275, 0, 42, 40);
            monster.egg = new GameData.EggData(1, 0, row[1], row[2]);
            if (quality == 9) s.actor(256, 1015, 42, 40);
            s.flags[795] = 1;
            s.start();
            s.run(0x6a3, egg, 3);
            s.ticks(6);
            assertTrue(s.world.actors().stream().anyMatch(o -> o.shapeIndex == (row[2] & 1023)), "egg " + quality);
        }
    }

    @Test public void isleTravel() {
        for (int[] row : new int[][]{{793,8}, {808,10}, {834,9}, {0,0}}) {
            Scene s = new Scene("isle-travel-" + row[1]);
            var egg = s.item(275, 0, 42, 40);
            s.item(854, row[1] == 8 ? 16 : row[1] == 10 ? 14 : 15, 2170, 1637);
            s.start();
            if (row[0] != 0) {
                s.flags[row[0]] = 1;
                s.carry(955, 0, row[1]);
            }
            s.run(0x6f9, egg, 1);
            s.ticks(5);
            assertEquals(ActorMotion.x(s.avatar), 2168);
            assertEquals(ActorMotion.y(s.avatar), 1637);
        }
    }

    @Test public void isleQuake() {
        for (boolean near : new boolean[]{true, false}) {
            Scene s = new Scene("isle-quake-" + near);
            var object = s.item(354, 0, near ? 42 : 65, 40);
            s.start();
            s.world.setFlag(s.avatar, 23, true);
            s.run(0x70a, object, 2);
            s.ticks(6);
        }
    }

    @Test public void golemHeart() {
        for (boolean heart : new boolean[]{true, false}) {
            Scene s = new Scene("golem-" + heart);
            var body = s.item(414, 4, 2487, 1736);
            var golem = s.actor(256, 1015, 2489, 1736);
            var egg = s.item(275, 0, 2486, 1736);
            assertTrue(new ActorMotion(s.map.collision, s.avatar).move(2485, 1736, 0));
            s.start();
            var inv = s.world.inventoryFor(s.avatar);
            assertTrue(inv.add(body, 1, 797, 243, 4));
            assertTrue(inv.add(golem, 1, 797, 244, 4));
            if (heart) assertTrue(inv.add(body, 1, 203, 0, 10));
            s.run(0x714, egg, 2);
            s.ticks(20);
        }
    }

    @Test public void fieldExpiry() {
        for (int shape : new int[]{895, 768}) {
            Scene s = new Scene("expiry-" + shape);
            s.start();
            int spell = shape == 895 ? 0x66e : 0x67b;
            assertNull(s.scripts.castSpell(spell - SpellCatalog.BASE, s.avatar, null, false, List.of(0, 44, 40, 0)));
            var field = s.avatar.currentChunk.objects.stream().filter(o -> o.shapeIndex == shape).findFirst().orElseThrow();
            s.ticks(85);
            assertNotNull(field.currentChunk);
            s.ticks(110);
            assertNull(field.currentChunk);
        }
    }

    @Test public void isolatedDelayHelper() throws Exception {
        // No installed caller found. Supply only the two arguments (frame command, object)
        // in a temporary caller. The delay and scheduling intrinsic belong to original 0930.
        Scene s = new Scene("synthetic-caller-0930");
        var target = s.item(787, 0, 42, 40);
        s.start();
        var caller = UsecodeTest.function(0x7ffd, 0, 1, "", new int[]{0x930},
                0x44,1, 0x44,0x46, 0x1e,2,0, 0x3e, 0x24,0,0, 0x12,0,0, 0x25);
        var archive = Files.readAllBytes(Path.of(TestGameData.directory(), "USECODE"));
        var session = new Usecode(UsecodeTest.join(archive, caller)).start(0x7ffd, target, s.flags, s.world);
        assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
        assertEquals(target.frameIndex, 0);
        s.ticks(2);
        assertEquals(target.frameIndex, 1);
    }

    @Test public void questMagic() {
        Scene s = new Scene("quest-magic");
        var door = s.item(376, 11, 42, 40);
        var field = s.item(895, 0, 44, 40);
        s.start();
        assertNull(s.scripts.castSpell(0x667 - SpellCatalog.BASE, s.avatar, door, false, null));
        assertEquals(door.frameIndex, 11);
        s.ticks(10);
        assertEquals(door.frameIndex, 8);
        assertNull(s.scripts.castSpell(0x66a - SpellCatalog.BASE, s.avatar, field, false, null));
        s.ticks(10);
        assertNull(field.currentChunk);
        assertEquals(s.fizzles, 0);
    }

    @Test public void spellFailures() {
        for (int id : new int[]{0x667,0x66a,0x640,0x642,0x646,0x649,0x651,0x652,0x655,0x656,
                0x658,0x659,0x65c,0x65e,0x65f,0x661,0x668,0x66b,0x66c,0x66d,0x66e,0x672,
                0x675,0x676,0x678,0x679,0x67a,0x67c,0x681,0x684,0x686}) {
            Scene s = new Scene("magic-storm-" + Integer.toHexString(id));
            int shape = id == 0x667 ? 376 : id == 0x66a ? 895 : id == 0x651 ? 722 : id == 0x678 ? 915 : 338;
            var target = s.item(shape, id == 0x667 ? 11 : 0, 42, 40);
            s.start();
            s.world.weather.set(3, 15, 0, null);
            assertNull(s.scripts.castSpell(id - SpellCatalog.BASE, s.avatar, target, false, null));
            s.ticks(15);
            assertFalse(s.scripts.casting(s.avatar));
            // Delayed Blast passes an unset local instead of the caster during a storm.
            assertEquals(s.fizzles, id == 0x67a ? 0 : 1, Integer.toHexString(id));
            if (id == 0x667) assertEquals(target.frameIndex, 11);
            if (id == 0x66a) assertNotNull(target.currentChunk);
        }
        Scene s = new Scene("cure-nonactor");
        var target = s.item(338, 0, 42, 40);
        s.start();
        assertNull(s.scripts.castSpell(9, s.avatar, target, false, null));
        s.ticks(15);
        assertEquals(s.fizzles, 1);
    }
}
