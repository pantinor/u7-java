package ultima7;

import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;

public class PartyCombatTest {
    private static final class Party implements AutoCloseable {
        final Fixture f = new Fixture(9, 8, NpcSimulation.FOLLOW, NpcSimulationTest.timetable(new int[0][]));
        final ObjectEntry leader = f.avatar, member = f.npc;
        final ObjectEntry near = f.person(2, 13, 8, NpcSimulation.COMBAT);
        final ObjectEntry far = f.person(3, 16, 10, NpcSimulation.COMBAT);
        final WorldCollision map = f.data.collision;
        final UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
        final NpcSimulation sim = new NpcSimulation(map, NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
        final CombatControls controls = new CombatControls(world, sim, new PlayerMovement(map, 4, leader), map, line -> {});
        final Inventory inventory = world.inventoryFor(member);
        Party() {
            world.setFlag(member, 6, true);
            for (var foe : List.of(near, far)) {
                world.intrinsic(0x3d, new Object[]{foe, CombatAI.EVIL}, foe);
                foe.npc.attackMode = CombatAI.MANUAL;
            }
            stat(near, 0, 10);
            stat(member, 1, 30);
        }

        void equipBook(int id) throws Exception {
            var bookShape = f.data.shape(761, false, false, 1, 1, 1);
            bookShape.tfa[1] = ShapeClass.SPELLBOOK.id;
            bookShape.weight = 1;
            f.data.shape(842, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
            f.data.shape(856, false, false, 1, 1, 1).frames = map.record(100).frames;
            Equipment.load(GameDataLoader.STATIC_DIR, f.data.records);
            byte[] flags = new byte[2048];
            flags[0x3b] = 1;
            new UsecodeScheduler(new Usecode(Path.of(TestGameData.directory(), "USECODE")), flags, world,
                    map, (actor, session) -> fail("Unexpected prompt"), line -> { if (line.contains("failed")) fail(line); });
            stat(member, 8, 12800);
            stat(member, 6, 30);
            stat(member, 5, 15);
            var book = inventory.create(761, 0, 0);
            book.spellbook.learn(id);
            if (SpellCatalog.offensive(id)) book.spellbook.bookmark = id;
            assertTrue(inventory.transfer(book, member));
            assertNull(inventory.ready(book, Equipment.Slot.OTHER_HAND));
            for (int i = 0; i < 8; i++) inventory.addLoot(member, 1, 842, 0, i);
        }

        void stat(ObjectEntry actor, int id, int delta) {
            world.intrinsic(0x21, new Object[]{actor, id, delta}, actor);
        }

        void run(int ticks) {
            for (int i = 0; i < ticks; i++) sim.act(.05f);
        }

        @Override public void close() { f.close(); }
    }

    @Test public void preferencesAndDirectOrders() {
        try (Party p = new Party()) {
            p.world.partyMode(p.member, CombatAI.WEAKEST);
            p.world.partyMode(p.leader, CombatAI.STRONGEST);
            p.run(1);
            assertSame(p.sim.state(p.member).opponent, p.far);
            assertSame(p.controls.engagedOpponent(), p.near);
            p.world.partyMode(p.member, CombatAI.MANUAL);
            p.world.partyMode(p.leader, CombatAI.MANUAL);
            p.run(1);
            assertNull(p.sim.state(p.member).opponent);
            assertNull(p.controls.engagedOpponent());
            p.controls.select(p.member);
            p.controls.select(p.far);
            p.run(2);
            assertSame(p.sim.opponent(p.member), p.far);
        }
    }

    @Test public void protectorInterceptsAttackOnGuardedMember() {
        try (Party p = new Party()) {
            p.world.guardMember(p.leader);
            p.world.partyMode(p.member, CombatAI.PROTECT);
            p.run(1);
            p.sim.state(p.far).opponent = p.leader;
            var ai = new CombatAI(p.world, p.map, p.leader);
            ai.beginScan(List.of(p.sim.state(p.near), p.sim.state(p.far), p.sim.state(p.member)));
            assertSame(ai.choose(p.sim.state(p.member), 0), p.far);
        }
    }

    @Test public void flankAndDefendReactToWhoIsFighting() {
        try (Party p = new Party()) {
            p.run(1);
            var ai = new CombatAI(p.world, p.map, p.leader);
            var states = List.of(p.sim.state(p.near), p.sim.state(p.far), p.sim.state(p.member));
            p.world.partyMode(p.member, CombatAI.DEFEND);
            p.sim.state(p.far).opponent = p.member;
            ai.beginScan(states);
            assertSame(ai.choose(p.sim.state(p.member), 0), p.far);
            p.world.partyMode(p.member, CombatAI.FLANK);
            p.world.partyMode(p.leader, CombatAI.WEAKEST);
            ai.beginScan(states);
            assertSame(ai.chooseAvatar(null, null), p.far);
            assertSame(ai.choose(p.sim.state(p.member), 0), p.far);
            assertSame(ai.flankPartner(p.member, p.far), p.leader);
        }
    }

    @Test public void fleeStaysNearPartyAndManualAttackOverridesIt() {
        try (Party p = new Party()) {
            p.world.partyMode(p.member, CombatAI.FLEE);
            p.run(35);
            assertNull(p.sim.opponent(p.member));
            assertTrue(CombatAI.distance(p.member, p.near) >= 6);
            assertTrue(CombatAI.distance(p.member, p.leader) <= 8);
            p.controls.select(p.member);
            p.controls.select(p.near);
            p.run(1);
            assertSame(p.sim.opponent(p.member), p.near);
        }
    }

    @Test public void bowQuiverAndFallback() throws Exception {
        try (Party p = new Party()) {
            for (int shape : new int[]{597, 599, 722}) p.f.data.shape(shape, false, false, 1, 1, 0).weight = 1;
            p.map.record(722).tfa[1] = ShapeClass.QUANTITY.id;
            Equipment.load(GameDataLoader.STATIC_DIR, p.f.data.records);
            for (int shape : new int[]{597, 599, 722}) p.inventory.addLoot(p.member, 1, shape, 0, 0);
            p.run(1);
            var stats = p.world.combatStats(p.member, 4);
            assertEquals(stats.shot.weapon.num, 597);
            assertTrue(p.member.contents.stream().anyMatch(i -> i.shapeIndex == 722 && i.inventorySlot == Equipment.Slot.QUIVER.id));
            for (int i = 0; i < 60 && p.sim.combat.projectiles.isEmpty(); i++) p.run(1);
            assertFalse(p.sim.combat.projectiles.isEmpty());
            assertSame(p.sim.combat.projectiles.get(0).actor, p.member);
            p.run(14);
            assertTrue(p.member.contents.stream().anyMatch(i -> i.shapeIndex == 599 && i.inventorySlot == Equipment.Slot.HAND.id));
        }
    }

    @Test public void companionCastsEquippedSpellOnLand() throws Exception {
        try (Party p = new Party()) {
            p.equipBook(SpellCatalog.FIRE_BLAST);
            for (int i = 0; i < 60 && p.sim.combat.projectiles.isEmpty(); i++) p.run(1);
            assertFalse(p.sim.combat.projectiles.isEmpty());
            var shot = p.sim.combat.projectiles.get(0);
            assertSame(shot.actor, p.member);
            assertSame(shot.target, p.near);
            assertEquals(shot.shot.weapon.num, 856);
            assertEquals(p.world.actorProperties(p.member)[5], 13);
            assertEquals(p.world.actorProperties(p.leader)[5], 0);
        }
    }

    @Test public void companionAidUsesOriginalSpells() throws Exception {
        for (int id : new int[]{SpellCatalog.CURE, SpellCatalog.HEAL, SpellCatalog.GREAT_HEAL, SpellCatalog.PROTECTION}) {
            try (Party p = new Party()) {
                p.equipBook(id);
                if (id == SpellCatalog.CURE) p.world.setFlag(p.leader, StatusEffects.POISON, true);
                else p.stat(p.leader, 3, -12);
                p.run(6);
                assertEquals(p.world.actorProperties(p.member)[5], 15);
                p.member.npc.autoAid = true;
                p.run(40);
                assertEquals(p.world.actorProperties(p.member)[5], 15 - id / 8, "Spell " + id);
                if (id == SpellCatalog.CURE) assertEquals(p.world.objectFlags(p.leader) & 256, 0L);
                else if (id == SpellCatalog.PROTECTION) assertTrue((p.world.objectFlags(p.leader) & 512) != 0);
                else assertTrue(p.world.health(p.leader) > 6);
            }
        }
    }
}
