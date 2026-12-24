package ultima7;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;
import ultima7.Shapes.ShapeClass;

public class CombatMagicTest {
    static final class Scene implements AutoCloseable {
        final Fixture f = new Fixture(15, 8, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]));
        final List<String> messages = new ArrayList<>();
        final Inventory inventory = f.world.inventoryFor(f.avatar);
        final UsecodeScheduler scripts;
        final byte[] flags = new byte[2048];
        final SpellCasting magic;
        final ObjectEntry book;
        final CombatControls controls;

        Scene(int spell, int mana) throws Exception {
            f.data.shape(761, false, false, 1, 1, 1).tfa[1] = ShapeClass.SPELLBOOK.id;
            f.data.shape(842, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
            for (int id : new int[]{72, 80, 280, 281, 408, 424, 443, 527, 540, 639, 807, 856}) {
                f.data.shape(id, false, false, 1, 1, 1).frames = f.data.records.get(100).frames;
            }
            f.data.records.get(761).weight = 20;
            Equipment.load(GameDataLoader.STATIC_DIR, f.data.records);
            flags[0x3b] = 1;
            scripts = new UsecodeScheduler(new Usecode(Path.of(TestGameData.directory(), "USECODE")),
                    flags, f.world, f.data.collision, (a, s) -> fail(s.error()), messages::add);
            controls = new CombatControls(f.world, f.sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, messages::add);
            f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.avatar);
            stat(8, 12800);
            stat(6, 30);
            stat(5, mana);
            stat(1, 20);
            book = inventory.create(761, 0, 0);
            assertTrue(inventory.transfer(book, f.avatar));
            magic = new SpellCasting(inventory, f.world, scripts, book);
            book.spellbook.learn(spell);
            book.spellbook.bookmark = spell;
            for (int i = 0; i < 8; i++) assertTrue(inventory.add(f.avatar, 2, 842, 0, i));
        }

        void stat(int id, int amount) {
            f.world.intrinsic(0x21, new Object[]{f.avatar, id, amount}, f.avatar);
        }

        int mana() { return f.world.actorProperties(f.avatar)[5]; }

        @Override public void close() { f.close(); }
    }

    private SpellCasting companionBook(Scene s, int spell) {
        var f = s.f;
        f.world.setFlag(f.npc, 6, true);
        var book = s.inventory.create(761, 0, 0);
        assertTrue(s.inventory.transfer(book, f.npc));
        book.spellbook.learn(spell);
        return new SpellCasting(s.inventory, f.world, s.scripts, book);
    }

    private void trainCompanion(Scene s) {
        for (int[] prop : new int[][]{{8, 12800}, {6, 20}, {5, 15}, {2, 25}}) {
            s.f.world.intrinsic(0x21, new Object[]{s.f.npc, prop[0], prop[1]}, s.f.avatar);
        }
        for (int i = 0; i < 8; i++) assertTrue(s.inventory.add(s.f.npc, 2, 842, 0, i));
    }

    @Test public void manualCastUsesCarrierAndNeverBorrowsFromAvatar() throws Exception {
        try (Scene s = new Scene(9, 12)) {
            var f = s.f;
            SpellCasting companion = companionBook(s, 9);
            assertSame(companion.inventory.holder, f.npc);
            assertEquals(companion.cast(9, f.avatar), "Not enough mana.");
            f.world.intrinsic(0x21, new Object[]{f.npc, 6, 2}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.npc, 5, 2}, f.avatar);
            assertEquals(companion.cast(9, f.avatar), "Missing reagents.");
            assertTrue(s.inventory.add(f.npc, 1, 842, 0, 4));
            assertTrue(s.inventory.add(f.npc, 1, 842, 0, 5));
            f.world.setFlag(f.avatar, StatusEffects.POISON, true);
            assertNull(companion.cast(9, f.avatar));
            assertTrue(s.scripts.casting(f.npc));
            assertFalse(s.scripts.casting(f.avatar));
            for (int i = 1; i <= 20; i++) s.scripts.update(i * .12, 12);
            assertEquals(f.world.rawFlags(f.avatar) & 256L, 0L);
            assertEquals(f.world.actorProperties(f.npc)[5], 1);
            assertEquals(companion.counts(f.npc)[4], 0);
            assertEquals(companion.counts(f.avatar)[4], 2);
            assertEquals(s.mana(), 12);
        }
    }

    @Test public void queuedTileAndLocateUseTheCompanionsPosition() throws Exception {
        try (Scene s = new Scene(14, 12)) {
            var f = s.f;
            SpellCasting companion = companionBook(s, 14);
            trainCompanion(s);
            assertNull(companion.cast(14, null));
            for (int i = 1; i <= 24; i++) s.scripts.update(i * .12, 12);
            // The companion at x=15 and Avatar at x=8 are on opposite sides of a longitude line.
            assertTrue(s.messages.stream().anyMatch(line -> line.contains("91 West")), s.messages.toString());
            companion.book.spellbook.learn(65);
            s.controls.togglePause();
            s.controls.queueTile(companion, 65, 17, 8, 0);
            assertNull(s.controls.order(f.avatar));
            assertSame(s.controls.order(f.npc).magic, companion);
            s.controls.togglePause();
            s.controls.update();
            for (int i = 25; i <= 48; i++) s.scripts.update(i * .12, 12);
            assertSame(f.sim.combat.projectiles.get(0).actor, f.npc);
            assertEquals(s.mana(), 12);
        }
    }

    @Test public void pausedCastsAreIndependentAndRecheckBookOwnership() throws Exception {
        try (Scene s = new Scene(13, 12)) {
            var f = s.f;
            SpellCasting companion = companionBook(s, 13);
            trainCompanion(s);
            s.controls.togglePause();
            s.controls.queueSpell(s.magic, 13, null);
            s.controls.queueSpell(companion, 13, null);
            assertSame(s.controls.order(f.npc).magic, companion);
            assertSame(s.controls.order(f.avatar).magic, s.magic);
            s.controls.update();
            assertEquals(f.world.actorProperties(f.npc)[5], 15);
            s.controls.togglePause();
            s.controls.update();
            assertEquals(f.world.actorProperties(f.npc)[5], 14);
            assertEquals(s.mana(), 11);
            assertNull(s.controls.order(f.npc));
            assertNull(s.controls.order(f.avatar));
            for (int i = 1; i <= 20; i++) s.scripts.update(i * .12, 12);
            s.controls.togglePause();
            s.controls.queueSpell(companion, 13, null);
            assertTrue(s.inventory.transfer(companion.book, f.avatar));
            s.controls.togglePause();
            s.controls.update();
            assertEquals(f.world.actorProperties(f.npc)[5], 14);
            assertEquals(s.mana(), 11);
            assertTrue(s.messages.contains("Spellbook is no longer accessible."));
        }
    }

    @Test public void companionProjectileUsesCarriersPositionAndIntelligence() throws Exception {
        try (Scene s = new Scene(57, 12)) {
            var f = s.f;
            SpellCasting companion = companionBook(s, 57);
            trainCompanion(s);
            byte[] monsters = new byte[26];
            monsters[0] = 1;
            monsters[1] = 100;
            MonsterData.decode(monsters, f.data.records);
            var enemy = f.person(2, 19, 8, NpcSimulation.WAIT);
            f.world.registerCreature(enemy);
            f.world.setCreatureSide(enemy, CombatAI.EVIL);
            assertNotNull(s.magic.offensiveTarget(enemy));
            assertNull(companion.offensiveTarget(enemy));
            assertNull(companion.cast(57, enemy));
            for (int i = 1; i <= 20; i++) s.scripts.update(i * .12, 12);
            assertSame(f.sim.combat.projectiles.get(0).actor, f.npc);
            assertEquals(s.mana(), 12);
            assertEquals(f.world.actorProperties(f.npc)[5], 8);
            f.world.weaponHit(f.npc, enemy, SpellCatalog.BASE + SpellCatalog.DEATH_BOLT);
            s.scripts.update(3, 12);
            assertTrue(f.world.isDead(enemy), s.messages.toString());
        }
    }

    @DataProvider public Object[][] missiles() {
        return new Object[][]{{18, 856}, {24, 281}, {40, 80}, {28, 408}, {30, 424}, {31, 72}, {33, 807}, {57, 527}};
    }

    @Test(dataProvider = "missiles")
    public void originalScriptFiresOneProjectile(int spell, int weapon) throws Exception {
        try (Scene s = new Scene(spell, 15)) {
            var f = s.f;
            assertNull(f.world.combatBook(f.avatar));
            assertEquals(s.magic.opponents(), List.of(f.npc));
            assertNull(s.magic.cast(spell, f.npc));
            assertNotNull(s.magic.cast(spell, f.npc));
            for (int i = 1; i <= 20; i++) s.scripts.update(i * .12, 12);
            assertEquals(f.sim.combat.projectiles.size(), 1, s.messages.toString());
            var p = f.sim.combat.projectiles.get(0);
            assertSame(p.target, f.npc);
            assertEquals(p.shot.weapon.num, weapon);
            assertEquals(s.mana(), 15 - spell / 8);
            int[] counts = s.magic.counts(f.avatar);
            for (int i = 0; i < 8; i++) {
                assertEquals(counts[i], 2 - ((SpellCatalog.RECIPES[spell] >> i) & 1));
            }
        }
    }

    @Test(dataProvider = "missiles")
    public void automaticCombatUsesOriginalSpell(int spell, int weapon) throws Exception {
        try (Scene s = new Scene(spell, 15)) {
            var f = s.f;
            assertNull(s.inventory.ready(s.book, Equipment.Slot.OTHER_HAND));
            s.controls.select(f.npc);
            for (int i = 0; i < 60 && f.sim.combat.projectiles.isEmpty(); i++) f.sim.act(.05f);
            assertEquals(f.sim.combat.projectiles.size(), 1, s.messages.toString());
            assertEquals(f.sim.combat.projectiles.get(0).shot.weapon.num, weapon);
            assertEquals(s.mana(), 15 - spell / 8);
            assertFalse(f.sim.combat.ready(f.avatar));
        }
    }

    @Test public void autoCastSkipsProtectedAndAlreadyAffectedFoes() throws Exception {
        for (int spell : new int[]{24, 40}) {
            try (Scene s = new Scene(spell, 20)) {
                var f = s.f;
                f.world.intrinsic(0x4c, new Object[]{f.npc, f.avatar}, f.avatar);
                assertTrue(s.magic.usefulAgainst(f.npc));
                f.world.setFlag(f.npc, StatusEffects.PROTECTION, true);
                assertFalse(s.magic.usefulAgainst(f.npc));
                f.world.setFlag(f.npc, StatusEffects.PROTECTION, false);
                f.world.setFlag(f.npc, spell == 24 ? StatusEffects.CURSE : StatusEffects.CHARM, true);
                assertFalse(s.magic.usefulAgainst(f.npc));
                if (spell == 40) assertFalse(f.sim.validOpponent(f.npc, f.avatar));
                f.world.effects.update(130);
                assertTrue(f.sim.validOpponent(f.npc, f.avatar));
                assertTrue(s.magic.usefulAgainst(f.npc));
            }
        }
    }

    @DataProvider public Object[][] wards() {
        return new Object[][]{{21, 9}, {27, 9}, {45, 0}, {62, 12}, {67, 0}};
    }

    @Test(dataProvider = "wards")
    public void partyWardsExpire(int spell, int flag) throws Exception {
        try (Scene s = new Scene(spell, 20)) {
            var f = s.f;
            f.world.setFlag(f.npc, 6, true);
            boolean single = spell == 21 || spell == 45;
            assertNull(s.magic.cast(spell, single ? f.npc : null));
            for (int i = 1; i <= 30; i++) s.scripts.update(i * .12, 12);
            long mask = 1L << flag;
            assertEquals(f.world.objectFlags(f.npc) & mask, mask, s.messages.toString());
            assertEquals(f.world.objectFlags(f.avatar) & mask, single ? 0L : mask);
            f.world.effects.update(130);
            assertEquals(f.world.objectFlags(f.npc) & mask, 0L);
            assertEquals(f.world.objectFlags(f.avatar) & mask, 0L);
        }
    }

    @DataProvider public Object[][] massEffects() {
        return new Object[][]{{35, 3}, {61, 2}};
    }

    @Test(dataProvider = "massEffects")
    public void massSpellsRollPerVisibleNonPartyTarget(int spell, int flag) throws Exception {
        try (Scene s = new Scene(spell, 20)) {
            var f = s.f;
            Usecode code = new Usecode(Path.of(TestGameData.directory(), "USECODE"));
            byte[] flags = new byte[2048];
            flags[0x3b] = 1;
            // Drive the original random branch deterministically, including the failed roll.
            for (int step = 0; step < 4; step++) {
                f.world.setFlag(f.npc, 6, step == 0);
                f.world.setFlag(f.npc, 0, step == 1);
                int roll = step == 2 ? 1 : 2;
                var session = code.start(SpellCatalog.BASE + spell, f.avatar, Usecode.DOUBLE_CLICK, flags,
                        (id, args, caller) -> id == 0x10 ? roll : f.world.intrinsic(id, args, caller));
                assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
                for (int i = 1; i <= 30; i++) s.scripts.update((step * 30 + i) * .12, 12);
                assertEquals((f.world.objectFlags(f.npc) & 1L << flag) != 0, step == 3, "step " + step);
                assertEquals(f.world.objectFlags(f.avatar) & 1L << flag, 0L);
            }
            if (spell == 61) assertEquals(f.world.combatAlignment(f.npc), CombatAI.GOOD);
            f.world.effects.update(130);
            assertEquals(f.world.combatAlignment(f.npc), CombatAI.EVIL);
            assertEquals(f.world.objectFlags(f.npc) & 1L << flag, 0L);
        }
    }

    @Test public void revealRemovesInvisibility() throws Exception {
        try (Scene s = new Scene(37, 20)) {
            var f = s.f;
            f.world.setFlag(f.npc, 0, true);
            assertNull(s.magic.cast(37, null));
            for (int i = 1; i <= 30; i++) s.scripts.update(i * .12, 12);
            assertEquals(f.world.objectFlags(f.npc) & 1L, 0L, s.messages.toString());
        }
    }

    @Test public void massSleepAndFearExcludeCaster() throws Exception {
        for (int spell : new int[]{47, 48}) {
            try (Scene s = new Scene(spell, 20)) {
                var f = s.f;
                f.world.intrinsic(0x21, new Object[]{f.npc, 2, 12}, f.avatar);
                assertNull(s.magic.cast(spell, null));
                for (int i = 1; i <= 30; i++) s.scripts.update(i * .12, 12);
                if (spell == 47) {
                    assertTrue(f.world.asleep(f.npc), s.messages.toString());
                    assertFalse(f.world.asleep(f.avatar));
                } else {
                    assertEquals(f.npc.npc.attackMode, 7, s.messages.toString());
                    assertNotEquals(f.avatar.npc.attackMode, 7);
                }
            }
        }
    }

    @Test public void automaticAcquisitionRepeatsUntilReagentsRunOut() throws Exception {
        try (Scene s = new Scene(18, 12)) {
            var f = s.f;
            s.stat(2, 20);
            f.world.intrinsic(0x21, new Object[]{f.npc, 0, 40}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.npc, 3, 40}, f.avatar);
            f.npc.npc.attackMode = 9; // Keep the target outside melee range after the last cast.
            f.sim.setSchedule(f.npc, NpcSimulation.COMBAT);
            assertNull(s.inventory.ready(s.book, Equipment.Slot.HAND));
            f.run(5);
            assertEquals(s.mana(), 8, s.messages.toString());
            assertEquals(s.magic.counts(f.avatar)[0], 0);
            assertFalse(s.magic.readyForCombat());
            assertFalse(f.sim.combat.inReach(f.data.collision, f.avatar, f.npc));
        }
    }

    @Test public void rejectsFriendlyDistantAndObstructedTargets() throws Exception {
        try (Scene s = new Scene(18, 15)) {
            var f = s.f;
            assertNotNull(s.magic.cast(18, f.avatar));
            f.world.setFlag(f.npc, 6, true);
            assertNotNull(s.magic.cast(18, f.npc));
            f.world.setFlag(f.npc, 6, false);
            var motion = new ActorMotion(f.data.collision, f.npc);
            motion.move(18, 8, 0);
            assertNotNull(s.magic.cast(18, f.npc));
            motion.move(17, 8, 0);
            assertNull(s.magic.offensiveTarget(f.npc));
            f.data.shape(101, true, false, 1, 1, 6);
            f.data.object(101, 12, 8, 0);
            assertNotNull(s.magic.cast(18, f.npc));
            assertTrue(s.magic.opponents().isEmpty());
            assertEquals(s.mana(), 15);
            assertEquals(s.magic.counts(f.avatar)[0], 2);
        }
    }

    @Test public void autoCastSpendsActionThenReadiesWeapon() throws Exception {
        try (Scene s = new Scene(18, 2)) {
            var f = s.f;
            var sword = f.data.shape(123, false, false, 1, 1, 1);
            sword.weight = 10;
            sword.damage = 7;
            sword.readyType = 3;
            ObjectEntry blade = s.inventory.create(123, 0, 0);
            assertTrue(s.inventory.transfer(blade, f.avatar));
            assertNull(s.inventory.ready(s.book, Equipment.Slot.HAND));
            s.controls.select(f.npc);
            assertFalse(s.controls.stepAvatar());
            f.run(.2);
            assertEquals(s.mana(), 2);
            f.run(.3);
            assertEquals(s.mana(), 0, s.messages.toString());
            assertTrue(s.scripts.controls(f.avatar));
            assertFalse(f.sim.combat.ready(f.avatar));
            f.run(1.5);
            assertEquals(blade.inventorySlot, Equipment.Slot.HAND.id);
            assertEquals(s.book.inventorySlot, Equipment.Slot.OTHER_HAND.id);
            assertEquals(s.magic.counts(f.avatar)[0], 1);
            assertEquals(s.mana(), 0);
        }
    }

    @Test public void queuedSpellRechecksTargetOnResume() throws Exception {
        try (Scene s = new Scene(33, 8)) {
            s.controls.togglePause();
            s.controls.queueSpell(s.magic, 33, s.f.npc);
            s.f.run(1);
            assertEquals(s.mana(), 8);
            new ActorMotion(s.f.data.collision, s.f.npc).move(21, 8, 0);
            s.controls.togglePause();
            s.f.run(.1);
            assertEquals(s.mana(), 8);
            assertFalse(s.messages.isEmpty());
        }
    }
}
