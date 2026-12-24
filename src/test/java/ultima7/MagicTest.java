package ultima7;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;

public class MagicTest {
    private NpcSimulationTest.Fixture fixture() {
        return new NpcSimulationTest.Fixture(10, 8, 15, NpcSimulationTest.timetable(new int[0][]));
    }

    @Test public void regenerateOncePerHourUnlessHungryOrPoisoned() {
        try (var f = fixture()) {
            f.world.intrinsic(0x21, new Object[]{f.avatar, 6, 3}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 9, 31}, f.avatar);
            f.sim.setGameMinutes(419);
            f.run(4);
            assertEquals(f.world.actorProperties(f.avatar)[5], 0);
            f.run(2);
            assertEquals(f.world.actorProperties(f.avatar)[5], 1);
            f.world.setFlag(f.avatar, 8, true);
            f.world.recoverHourly();
            assertEquals(f.world.actorProperties(f.avatar)[5], 1);
            f.world.setFlag(f.avatar, 8, false);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 9, -31}, f.avatar);
            f.world.recoverHourly();
            assertEquals(f.world.actorProperties(f.avatar)[5], 1);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 9, 18}, f.avatar);
            for (int i = 0; i < 5; i++) f.world.recoverHourly();
            assertEquals(f.world.actorProperties(f.avatar)[5], 3);
        }
    }

    @Test public void combineAndPoolPreserveReagentFramesAndLocks() {
        try (var f = fixture()) {
            f.data.shape(842, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
            f.data.shape(522, false, false, 1, 1, 1).tfa[1] = ShapeClass.CONTAINER.id;
            Inventory inventory = new Inventory(f.data.records, f.avatar);
            assertTrue(inventory.add(f.avatar, 8, 842, 0, 4));
            assertTrue(inventory.add(f.avatar, 5, 842, 0, 5));
            assertTrue(inventory.add(f.avatar, 3, 842, 0, 4));
            assertNull(inventory.combineItems());
            assertEquals(f.avatar.contents.size(), 2);
            assertTrue(inventory.add(f.npc, 2, 842, 0, 5));
            assertTrue(inventory.add(f.npc, 1, 522, 0, 0));
            ObjectEntry locked = f.npc.contents.get(1);
            assertTrue(inventory.add(locked, 7, 842, 0, 5));
            assertEquals(inventory.poolReagents(List.of(f.avatar, f.npc)), 2);
            assertEquals(inventory.count(List.of(f.avatar), 842, -1, 4), 11);
            assertEquals(inventory.count(List.of(f.avatar), 842, -1, 5), 7);
            assertEquals(inventory.count(List.of(locked), 842, -1, 5), 7);
        }
    }

    @org.testng.annotations.DataProvider
    public Object[][] recoverySpells() {
        return new Object[][]{{20}, {25}, {44}, {63}, {68}};
    }

    @Test(dataProvider = "recoverySpells")
    public void originalRecoverySpell(int id) throws Exception {
        try (var f = fixture()) {
            f.data.shape(761, false, false, 1, 1, 1).tfa[1] = ShapeClass.SPELLBOOK.id;
            f.data.shape(842, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
            f.data.shape(400, true, false, 1, 1, 3).frames = f.data.records.get(100).frames;
            List<String> lines = new ArrayList<>();
            byte[] flags = new byte[2048];
            flags[0x3b] = 1;
            UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(Path.of(TestGameData.directory(), "USECODE")),
                    flags, f.world, f.data.collision, (actor, session) -> fail(session.error()), lines::add);
            f.world.setFlag(f.npc, 6, true);
            Inventory inventory = new Inventory(f.data.records, f.avatar);
            ObjectEntry book = inventory.create(761, 0, 0);
            assertTrue(inventory.transfer(book, f.avatar));
            SpellCasting magic = new SpellCasting(inventory, f.world, scripts, book);
            book.spellbook.learn(id);
            for (int i = 0; i < 8; i++) assertTrue(inventory.add(f.avatar, 2, 842, 0, i));
            f.world.intrinsic(0x21, new Object[]{f.avatar, 6, 15}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 5, 15}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 8, 12800}, f.avatar);
            f.world.applyCombatDamage(f.npc, id == 68 ? 30 : id == 44 ? 19 : 10);
            if (id == 44) assertTrue(f.world.asleep(f.npc));
            if (id == 20 || id == 63) f.world.setFlag(f.npc, 8, true);
            assertNull(magic.cast(id, SpellCatalog.targeted(id) ? f.npc : null));
            for (int i = 1; i <= 60; i++) scripts.update(i * .1, 12);
            assertEquals(f.world.health(f.npc), id == 20 ? 8 : id == 25 ? 13 : 18, lines.toString());
            assertEquals(f.world.objectFlags(f.npc) & 256, 0L, lines.toString());
            assertFalse(f.world.isDead(f.npc));
            assertFalse(f.world.asleep(f.npc));
            assertFalse(lines.stream().anyMatch(s -> s.contains("failed") || s.contains("not implemented")), lines.toString());
            assertEquals(f.world.actorProperties(f.avatar)[5], 15 - id / 8);
        }
    }

    @Test public void originalSpellCallbacksAndCastingLimits() throws Exception {
        String directory = TestGameData.directory();
        try (var f = fixture()) {
            f.data.shape(761, false, false, 1, 1, 1).tfa[1] = ShapeClass.SPELLBOOK.id;
            f.data.shape(842, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
            f.data.shape(377, false, false, 1, 1, 1).frames = f.data.records.get(100).frames;
            List<String> lines = new ArrayList<>();
            byte[] flags = new byte[2048];
            flags[0x3b] = 1;
            UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(Path.of(directory, "USECODE")),
                    flags, f.world, f.data.collision, (actor, session) -> fail(session.error()), lines::add);
            f.world.setFlag(f.npc, 6, true);
            Inventory inventory = new Inventory(f.data.records, f.avatar);
            ObjectEntry book = inventory.create(761, 0, 0);
            assertTrue(inventory.transfer(book, f.avatar));
            SpellCasting magic = new SpellCasting(inventory, f.world, scripts, book);
            for (int id : new int[]{0, 4, 8, 9, 13, 14, 15, 19}) book.spellbook.learn(id);
            assertNotNull(magic.cast(13, null));
            f.world.intrinsic(0x21, new Object[]{f.avatar, 6, 10}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 5, 10}, f.avatar);
            assertNotNull(magic.cast(13, null));
            assertEquals(f.world.actorProperties(f.avatar)[5], 10);
            for (int i = 0; i < 8; i++) assertTrue(inventory.add(f.avatar, 8, 842, 0, i));
            assertNotNull(magic.cast(19, null), "Level too low");
            f.world.intrinsic(0x21, new Object[]{f.avatar, 8, 200}, f.avatar);
            assertNotNull(magic.cast(9, null));
            assertEquals(f.world.actorProperties(f.avatar)[5], 10);
            assertEquals(magic.counts(f.avatar)[4], 8);
            int time = 0;
            for (int id : new int[]{0, 4, 8, 9, 13, 14, 15, 19}) {
                if (id == 0 || id == 15) f.world.setFlag(f.npc, 1, true);
                if (id == 9) f.world.setFlag(f.npc, 8, true);
                assertNull(magic.cast(id, f.npc), SpellCatalog.NAMES[id]);
                for (int i = 0; i < 16; i++) scripts.update(++time * .1, 12);
                if (id == 0 || id == 15) assertFalse(f.world.asleep(f.npc));
                if (id == 9) assertEquals(f.world.objectFlags(f.npc) & 256, 0L);
                if (id == 8) assertEquals(f.avatar.currentChunk.objects.stream().filter(o -> o.shapeIndex == 377).count(), 2L);
                assertEquals(f.avatar.frameIndex & 15, 0);
            }
            assertEquals(f.world.actorProperties(f.avatar)[5], 3);
            assertEquals(magic.counts(f.avatar)[7], 6);
            assertTrue(lines.stream().anyMatch(s -> s.contains("North")), lines.toString());
            SaveGame.World saved = new SaveGame.World();
            f.world.weather.capture(saved);
            assertTrue(saved.lightUntil > f.sim.gameMinutes());
            var controls = new CombatControls(f.world, f.sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, message -> fail(message));
            controls.togglePause();
            int garlic = magic.counts(f.avatar)[4];
            controls.queueSpell(magic, 9, f.npc);
            f.run(.5);
            assertEquals(f.world.actorProperties(f.avatar)[5], 3);
            assertEquals(magic.counts(f.avatar)[4], garlic);
            controls.togglePause();
            f.run(.1);
            assertEquals(f.world.actorProperties(f.avatar)[5], 2);
            assertEquals(magic.counts(f.avatar)[4], garlic - 1);
            assertNull(controls.order(f.avatar));
            assertFalse(lines.stream().anyMatch(s -> s.contains("failed") || s.contains("not implemented")), lines.toString());
        }
    }
}
