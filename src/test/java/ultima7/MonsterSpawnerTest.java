package ultima7;

import java.util.List;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.EggData;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class MonsterSpawnerTest {
    private UsecodeScheduler setup(Fixture f, int movement) throws Exception {
        byte[] data = new byte[26];
        data[0] = 1;
        data[1] = 100;
        data[3] = 48; // Strength 12
        data[4] = 40;
        data[5] = 12;
        data[6] = 34; // Combat 8, evil
        data[10] = (byte) movement;
        MonsterData.decode(data, f.data.records);
        return new UsecodeScheduler(new Usecode(UsecodeTest.function(1, 0, 0, "", new int[0], 0x25)),
                new byte[4], f.world, f.data.collision, (actor, session) -> fail("Unexpected dialogue"), line -> fail(line));
    }

    private ObjectEntry egg(Fixture f, int type, int schedule) {
        f.data.shape(42, false, false, 1, 1, 0);
        ObjectEntry egg = f.data.object(42, 11, 8, 0);
        egg.egg = new EggData(type, 100, schedule << 8 | 4, 100);
        return egg;
    }

    @Test(expectedExceptions = java.io.IOException.class)
    public void malformedMonsterTableIsRejected() throws java.io.IOException {
        MonsterData.decode(new byte[]{1, 0}, List.of());
    }

    @Test public void nightOnlyEncounterAndPartyExemption() throws Exception {
        try (Fixture f = new Fixture(20, 20, 15, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry source = egg(f, 1 | 0x80, 11);
            setup(f, MonsterData.WALK);
            f.run(.5);
            assertEquals(f.world.actors().size(), 2);
            ActorMotion avatar = new ActorMotion(f.data.collision, f.avatar);
            assertTrue(avatar.move(90, 90, 0));
            f.run(.2);
            f.sim.setGameMinutes(22 * 60);
            assertTrue(avatar.move(8, 8, 0));
            f.run(.2);
            ObjectEntry spawned = f.world.actor(-MonsterSpawner.FIRST_ID);
            assertSame(spawned.npc.spawnEgg, source);
            f.world.intrinsic(0x1e, new Object[]{spawned}, spawned);
            assertTrue(avatar.move(90, 90, 0));
            f.run(.2);
            assertSame(f.world.actor(-spawned.npc.id), spawned);
            assertEquals(f.sim.scheduleType(spawned), NpcSimulation.FOLLOW);
        }
    }

    @Test public void nightEncounterCanActivateWhileAlreadyInsideCache() throws Exception {
        try (Fixture f = new Fixture(20, 20, 15, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry source = egg(f, 1 | 0x80, 11);
            setup(f, MonsterData.WALK);
            f.run(.2);
            assertEquals(f.world.actors().size(), 2);
            f.sim.setGameMinutes(21 * 60);
            assertTrue(new ActorMotion(f.data.collision, f.avatar).move(9, 8, 0));
            f.run(.2);
            assertSame(f.world.actor(-MonsterSpawner.FIRST_ID).npc.spawnEgg, source);
        }
    }

    @Test public void failedOneShotRollIsCachedButNotSpent() throws Exception {
        try (Fixture f = new Fixture(20, 20, 15, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry source = egg(f, 1 | EggActivation.ONCE, 11);
            source.egg = new EggData(source.egg.typeWord, 45, source.egg.data1, source.egg.data2);
            UsecodeScheduler scripts = setup(f, MonsterData.WALK);
            var eggs = new EggActivation(f.data.collision, scripts, f.world.encounters(f.data.collision),
                    new java.util.Random() {
                        int attempts;
                        @Override public int nextInt(int bound) { return attempts++ == 0 ? 45 : 44; }
                    });
            ActorMotion traveler = new ActorMotion(f.data.collision, f.avatar);
            for (int x : new int[]{8, 9, 45, 8, 48}) {
                assertTrue(traveler.move(x, 8, 0));
                eggs.update(f.avatar, true, 12, false);
                assertEquals(f.world.actors().size(), 2);
                assertEquals(source.egg.typeWord & EggActivation.HATCHED, 0);
            }
            assertTrue(traveler.move(8, 8, 0));
            eggs.update(f.avatar, true, 12, false);
            assertEquals(f.world.actors().size(), 3);
            assertTrue((source.egg.typeWord & EggActivation.HATCHED) != 0);
        }
    }

    @Test public void oneShotSurvivorPersistsUntilKilled() throws Exception {
        try (Fixture f = new Fixture(20, 20, 15, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry egg = egg(f, 1 | EggActivation.ONCE, NpcSimulation.SLEEP);
            setup(f, MonsterData.WALK);
            f.run(1);
            ObjectEntry actor = f.world.actor(-MonsterSpawner.FIRST_ID);
            assertSame(actor.npc.spawnEgg, egg);
            assertEquals(f.world.intrinsic(0x3c, new Object[]{actor}, actor), 2);
            assertTrue(f.world.cannotAct(actor, false));
            f.world.applyCombatDamage(actor, 1);
            int hp = f.world.health(actor);
            ActorMotion avatar = new ActorMotion(f.data.collision, f.avatar);
            assertTrue(avatar.move(90, 90, 0));
            f.run(.2);
            assertSame(f.world.actor(-actor.npc.id), actor);
            assertTrue(avatar.move(8, 8, 0));
            f.run(.2);
            assertSame(f.world.actor(-actor.npc.id), actor);
            assertEquals(f.world.health(actor), hp);
            assertEquals(f.world.actors().size(), 3);
            f.world.applyCombatDamage(actor, 100);
            assertNull(f.world.actor(-actor.npc.id));
            assertTrue(avatar.move(90, 90, 0));
            f.run(.2);
            assertTrue(avatar.move(8, 8, 0));
            f.run(.2);
            assertTrue((egg.egg.typeWord & EggActivation.HATCHED) != 0);
            assertEquals(f.world.actors().size(), 2);
        }
    }

    @Test public void blockedOneShotCanRetryOnceTerrainAllowsPlacement() throws Exception {
        try (Fixture f = new Fixture(20, 20, 15, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry egg = egg(f, 1 | 7 << 4 | EggActivation.ONCE, 17);
            f.data.shape(41, false, true, 1, 1, 0);
            UsecodeScheduler scheduler = setup(f, MonsterData.SWIM);
            scheduler.schedule(egg, List.of(0x48), 1);
            f.run(.5);
            assertEquals(f.world.actors().size(), 2);
            assertEquals(egg.egg.typeWord & EggActivation.HATCHED, 0);
            f.data.terrain(13, 8, 41);
            scheduler.schedule(egg, List.of(0x48), 1);
            f.run(.5);
            assertEquals(f.world.actors().size(), 3);
            assertTrue((egg.egg.typeWord & EggActivation.HATCHED) != 0);
        }
    }

    @Test public void scriptedHatchRespectsTerrainAndDoesNotDuplicate() throws Exception {
        try (Fixture f = new Fixture(20, 20, 15, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry egg = egg(f, 1 | 7 << 4, 17);
            f.data.shape(41, false, true, 1, 1, 0);
            f.data.terrain(13, 8, 41);
            UsecodeScheduler scheduler = setup(f, MonsterData.SWIM);
            f.run(.2);
            assertEquals(f.world.actors().size(), 2);
            scheduler.schedule(egg, List.of(0x48, 0x48), 1);
            f.run(.5);
            assertEquals(f.world.actors().size(), 3);
            ObjectEntry fish = f.world.actor(-MonsterSpawner.FIRST_ID);
            assertEquals(ActorMotion.x(fish), 13);
            assertEquals(ActorMotion.y(fish), 8);
            assertEquals(f.sim.scheduleType(fish), 17);
            assertEquals(f.data.collision.findWalkingLift(13, 8, 0, 4, f.avatar), -1);
        }
    }

    @Test public void spawnedOpponentFollowsThePartyAndIsReleasedOnDespawn() throws Exception {
        try (Fixture f = new Fixture(20, 20, 15, NpcSimulationTest.timetable(new int[0][]))) {
            egg(f, 1, NpcSimulation.COMBAT);
            setup(f, MonsterData.WALK);
            f.run(2);
            ObjectEntry creature = f.world.actor(-MonsterSpawner.FIRST_ID);
            assertSame(f.sim.state(creature).opponent, f.avatar);
            assertEquals(CombatAI.distance(creature, f.avatar), 1);
            assertTrue(new ActorMotion(f.data.collision, f.avatar).move(90, 90, 0));
            f.run(1);
            assertNull(f.sim.state(creature));
            assertFalse(f.sim.combat.ready(creature));
        }
    }

    @Test public void stationaryCreatureAvoidsOccupiedTile() throws Exception {
        try (Fixture f = new Fixture(11, 8, 15, NpcSimulationTest.timetable(new int[0][]))) {
            egg(f, 1, NpcSimulation.COMBAT);
            setup(f, 0);
            f.run(.2);
            ObjectEntry actor = f.world.actor(-MonsterSpawner.FIRST_ID);
            int x = ActorMotion.x(actor), y = ActorMotion.y(actor);
            assertFalse(x == 11 && y == 8);
            f.run(8);
            assertEquals(ActorMotion.x(actor), x);
            assertEquals(ActorMotion.y(actor), y);
        }
    }
}
