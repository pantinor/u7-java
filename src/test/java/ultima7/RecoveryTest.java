package ultima7;

import java.util.List;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class RecoveryTest {
    private Fixture fixture() {
        return new Fixture(10, 8, 15, NpcSimulationTest.timetable(new int[0][]));
    }

    @Test public void hourlyRecoveryRespectsPauseNutritionPoisonAndMagebane() {
        try (Fixture f = fixture()) {
            f.world.intrinsic(0x21, new Object[]{f.avatar, 9, 31}, f.avatar);
            f.world.applyCombatDamage(f.avatar, 2);
            f.world.applyCombatDamage(f.npc, 2);
            f.world.setFlag(f.npc, 8, true);
            f.world.setFlag(f.avatar, 31, true);
            f.sim.setGameMinutes(419);
            f.sim.pauseWhen(() -> true);
            f.run(6);
            assertEquals(f.world.health(f.avatar), 16);
            f.sim.pauseWhen(() -> false);
            f.run(5.1);
            assertEquals(f.world.health(f.avatar), 17);
            assertEquals(f.world.objectFlags(f.avatar) & (1L << 31), 0L);
            assertTrue(f.world.health(f.npc) <= 16);
            f.world.setFlag(f.npc, 8, false);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 9, -31}, f.avatar);
            int hp = f.world.health(f.npc);
            f.world.recoverHourly();
            assertEquals(f.world.health(f.avatar), 17);
            assertEquals(f.world.health(f.npc), hp + 1);
        }
    }

    @Test public void healingWakesKnockedOutActorsButLeavesNormalSleepAlone() {
        try (Fixture f = fixture()) {
            f.world.setFlag(f.npc, 6, true);
            f.world.intrinsic(0x21, new Object[]{f.npc, 9, -31}, f.npc);
            f.world.applyCombatDamage(f.npc, 19);
            f.world.setFlag(f.npc, 8, true);
            f.world.recoverHourly();
            f.world.recoverConsciousness(f.npc);
            assertEquals(f.world.health(f.npc), -1);
            f.world.setFlag(f.npc, 8, false);
            f.world.recoverHourly();
            assertEquals(f.world.health(f.npc), 0);
            assertTrue(f.world.asleep(f.npc));
            f.world.recoverHourly();
            assertEquals(f.world.health(f.npc), 1);
            assertFalse(f.world.asleep(f.npc));
            assertEquals(f.sim.wakeAt(f.npc), 0.0);
            f.world.applyCombatDamage(f.npc, 1);
            f.world.intrinsic(0x21, new Object[]{f.npc, 3, 5}, f.avatar);
            assertFalse(f.world.cannotAct(f.npc, false));
            f.world.setFlag(f.npc, 1, true);
            f.world.intrinsic(0x21, new Object[]{f.npc, 3, 50}, f.avatar);
            assertEquals(f.world.health(f.npc), 18);
            assertTrue(f.world.asleep(f.npc));
        }
    }

    @Test public void sleepingNpcAndStrongMonsterRecoverUpToStrength() {
        try (Fixture f = fixture()) {
            f.world.applyCombatDamage(f.npc, 10);
            f.sim.setSchedule(f.npc, NpcSimulation.SLEEP);
            f.world.recoverHourly();
            int hp = f.world.health(f.npc);
            assertTrue(hp >= 9 && hp <= 14);
            f.sim.setSchedule(f.npc, NpcSimulation.LOITER);
            f.npc.npc.spawnEgg = new ObjectEntry();
            f.world.intrinsic(0x21, new Object[]{f.npc, 0, 30}, f.avatar);
            f.world.recoverHourly();
            assertEquals(f.world.health(f.npc), hp + 3);
            for (int i = 0; i < 20; i++) f.world.recoverHourly();
            assertEquals(f.world.health(f.npc), 48);
        }
    }

    @Test public void resurrectionRestoresOnlyRemainingItemsAndConsumesBodyOnce() throws Exception {
        try (Fixture f = fixture()) {
            f.data.shape(400, true, false, 1, 1, 3).frames = f.data.records.get(100).frames;
            GameData.ShapeRecord gear = f.data.shape(101, false, false, 1, 1, 1);
            gear.readyType = Equipment.Slot.HAND.id;
            gear.weight = 1;
            new UsecodeScheduler(new Usecode(UsecodeTest.function(1, 0, 0, "", new int[0], 0x25)),
                    new byte[4], f.world, f.data.collision, (actor, session) -> fail(), line -> fail(line));
            f.world.setFlag(f.npc, 6, true);
            Inventory inventory = new Inventory(f.data.records, f.npc);
            ObjectEntry kept = inventory.create(101, 0, 0), looted = inventory.create(101, 0, 0);
            for (ObjectEntry item : List.of(kept, looted)) {
                item.owner = f.npc;
                f.npc.contents.add(item);
            }
            f.world.applyCombatDamage(f.npc, 30);
            ObjectEntry body = f.npc.body;
            assertNotNull(body);
            f.world.recoverHourly();
            f.world.intrinsic(0x21, new Object[]{f.npc, 3, 99}, f.avatar);
            assertTrue(f.world.isDead(f.npc));
            assertEquals(f.world.intrinsic(0x93, new Object[]{f.avatar}, f.avatar), List.of(body));
            Inventory.detach(looted);
            looted.owner = f.avatar;
            f.avatar.contents.add(looted);
            Inventory.detach(body);
            assertEquals(f.world.intrinsic(0x51, new Object[]{body}, f.avatar), 0);
            assertTrue(new ActorMotion(f.data.collision, body).move(12, 9, 0));
            assertSame(f.world.intrinsic(0x51, new Object[]{body}, f.avatar), f.npc);
            assertTrue(f.world.isDead(f.npc));
            f.run(.2);
            assertFalse(f.world.isDead(f.npc));
            assertEquals(f.world.health(f.npc), 18);
            assertEquals(ActorMotion.x(f.npc), 12);
            assertFalse(f.npc.hidden);
            assertNull(f.npc.body);
            assertNull(body.currentChunk);
            assertTrue(body.contents.isEmpty());
            assertSame(kept.owner, f.npc);
            assertEquals(kept.inventorySlot, Equipment.Slot.HAND.id);
            assertSame(looted.owner, f.avatar);
            assertEquals(f.sim.scheduleType(f.npc), NpcSimulation.FOLLOW);
            assertEquals(f.world.intrinsic(0x51, new Object[]{body}, f.avatar), 0);
            assertTrue(f.world.deadPartyNear(f.avatar).isEmpty());
        }
    }
}
