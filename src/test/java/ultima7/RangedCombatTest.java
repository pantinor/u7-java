package ultima7;

import java.io.IOException;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;
import ultima7.Shapes.ShapeClass;

public class RangedCombatTest {
    private Fixture encounter() throws IOException {
        Fixture f = new Fixture(15, 8, NpcSimulation.COMBAT, NpcSimulationTest.timetable(new int[0][]));
        for (GameData.Frame frame : f.allocated) frame.pixels.put(0, (byte) 1);
        f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.npc);
        f.world.intrinsic(0x21, new Object[]{f.npc, 1, 30}, f.npc);
        for (int id : new int[]{597, 598, 647, 948, 552, 630, 592, 722, 723, 558, 560, 556, 568, 554}) {
            f.data.shape(id, false, false, 1, 1, 1);
        }
        for (int id : new int[]{722, 723, 558, 560, 556, 568, 554}) {
            f.data.records.get(id).tfa[1] = ShapeClass.QUANTITY.id;
        }
        f.data.records.get(630).tfa[1] = ShapeClass.QUALITY.id;
        Equipment.load(GameDataLoader.STATIC_DIR, f.data.records);
        return f;
    }

    private ObjectEntry give(ObjectEntry owner, int shape, int amount, Equipment.Slot slot) {
        ObjectEntry item = new ObjectEntry();
        item.owner = owner;
        item.shapeIndex = shape;
        item.quality = amount;
        item.inventorySlot = slot == null ? -1 : slot.id;
        owner.contents.add(item);
        return item;
    }

    private Projectile launch(Fixture f) {
        for (int i = 0; i < 50 && f.sim.combat.projectiles.isEmpty(); i++) f.run(.05);
        assertFalse(f.sim.combat.projectiles.isEmpty());
        return f.sim.combat.projectiles.get(0);
    }

    @Test public void archerStandsStillConsumesAtReleaseAndHitsAfterFlight() throws Exception {
        try (Fixture f = encounter()) {
            give(f.npc, 597, 0, Equipment.Slot.HAND);
            ObjectEntry arrows = give(f.npc, 558, 2, Equipment.Slot.QUIVER);
            Projectile p = launch(f);
            assertEquals(ActorMotion.x(f.npc), 15);
            assertEquals(arrows.quality, 1);
            assertEquals(p.shot.sprite, 558);
            assertEquals(p.frame(), 20);
            assertEquals(f.world.health(f.avatar), 18);
            f.sim.pauseWhen(() -> true);
            f.run(1);
            assertEquals(p.age, 0.0);
            f.sim.pauseWhen(() -> false);
            f.world.setFlag(f.npc, 7, true);
            f.run(.5);
            assertTrue(f.world.health(f.avatar) < 18);
            assertTrue(f.sim.combat.projectiles.isEmpty());
        }
    }

    @Test public void quiverOverridesBagAndWrongAmmoCannotFire() throws Exception {
        try (Fixture f = encounter()) {
            give(f.npc, 597, 0, Equipment.Slot.HAND);
            ObjectEntry bag = give(f.npc, 0, 0, null);
            give(bag, 723, 9, null);
            assertFalse(f.sim.combat.inReach(f.data.collision, f.npc, f.avatar));
            give(bag, 560, 3, null);
            assertEquals(f.world.combatStats(f.npc).powers, 2);
            ObjectEntry arrow = give(f.npc, 556, 1, Equipment.Slot.QUIVER);
            var stats = f.world.combatStats(f.npc);
            assertEquals(stats.points, 12);
            assertEquals(stats.type, 2);
            assertEquals(stats.shot.range, 20);
            assertEquals(stats.shot.bonus, 9);
            assertSame(stats.shot.release(), arrow);
            assertNull(arrow.owner);
            assertEquals(f.world.combatStats(f.npc).powers, 2);
        }
    }

    @Test public void tripleCrossbowRequiresThreeAndWandsUseCharges() throws Exception {
        try (Fixture f = encounter()) {
            ObjectEntry weapon = give(f.npc, 647, 0, Equipment.Slot.HAND);
            ObjectEntry bolts = give(f.npc, 723, 2, Equipment.Slot.QUIVER);
            assertNull(f.world.combatStats(f.npc).shot);
            bolts.quality = 4;
            var shot = f.world.combatStats(f.npc).shot;
            assertEquals(shot.sprite, 948);
            shot.release();
            assertEquals(bolts.quality, 1);
            weapon.shapeIndex = 630;
            weapon.quality = 1;
            f.world.combatStats(f.npc).shot.release();
            assertEquals(weapon.quality, 0);
            assertNull(f.world.combatStats(f.npc).shot);
        }
    }

    @Test public void blastCanHurtShooterAndTarget() throws Exception {
        try (Fixture f = encounter()) {
            f.npc.tx = 10;
            give(f.npc, 597, 0, Equipment.Slot.HAND);
            give(f.npc, 554, 1, Equipment.Slot.QUIVER);
            Projectile p = launch(f);
            assertTrue(p.shot.explosive);
            f.run(.2);
            assertTrue(f.world.health(f.avatar) < 18);
            assertTrue(f.world.health(f.npc) < 18);
        }
    }

    @Test public void solidWallStopsShotIncludingAfterRelease() throws Exception {
        try (Fixture f = encounter()) {
            give(f.npc, 597, 0, Equipment.Slot.HAND);
            give(f.npc, 558, 1, Equipment.Slot.QUIVER);
            f.data.shape(110, true, false, 1, 1, 6);
            ObjectEntry wall = f.data.object(110, 12, 8, 0);
            assertFalse(f.sim.combat.inReach(f.data.collision, f.npc, f.avatar));
            Inventory.detach(wall);
            Projectile p = launch(f);
            f.data.object(110, 12, 8, 0);
            f.run(.55);
            assertTrue(p.blocked);
            assertEquals(f.world.health(f.avatar), 18);
        }
    }

    @Test public void avatarStopsAtRangeAndCanDodgeAnIncomingShot() throws Exception {
        try (Fixture f = encounter()) {
            give(f.avatar, 597, 0, Equipment.Slot.HAND);
            give(f.avatar, 558, 2, Equipment.Slot.QUIVER);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 1, 30}, f.avatar);
            f.world.setFlag(f.npc, 7, true);
            CombatControls controls = new CombatControls(f.world, f.sim,
                    new PlayerMovement(f.data.collision, 4, f.avatar), f.data.collision, message -> fail(message));
            controls.select(f.npc);
            assertFalse(controls.stepAvatar());
            Projectile p = launch(f);
            assertSame(p.actor, f.avatar);
            assertEquals(ActorMotion.x(f.avatar), 8);
            f.run(.45);
            assertTrue(f.world.health(f.npc) < 18);
        }
        try (Fixture f = encounter()) {
            give(f.npc, 597, 0, Equipment.Slot.HAND);
            give(f.npc, 558, 1, Equipment.Slot.QUIVER);
            launch(f);
            f.avatar.ty += 3;
            f.run(.45);
            assertEquals(f.world.health(f.avatar), 18);
        }
    }

    @Test public void thrownWeaponUsesMeleeUpCloseAndLandsAfterMiss() throws Exception {
        try (Fixture f = encounter()) {
            ObjectEntry spear = give(f.npc, 592, 0, Equipment.Slot.HAND);
            f.world.intrinsic(0x21, new Object[]{f.npc, 4, 12}, f.npc);
            assertNull(f.world.combatStats(f.npc, 1).shot);
            Projectile p = launch(f);
            assertSame(p.item, spear);
            assertNull(spear.owner);
            assertEquals(p.shot.range, 24);
            assertEquals(p.shot.bonus, 3);
            f.avatar.ty += 3;
            f.run(.45);
            assertNotNull(spear.currentChunk);
            assertEquals(ActorMotion.x(spear), 8);
            assertEquals(ActorMotion.y(spear), 8);
        }
    }

    @Test public void returningWeaponHasReturnFlightAndNoDuplicate() throws Exception {
        try (Fixture f = encounter()) {
            ObjectEntry weapon = give(f.npc, 552, 0, Equipment.Slot.HAND);
            Projectile p = launch(f);
            assertTrue(p.shot.returning);
            f.world.setFlag(f.npc, 7, true);
            f.run(.4);
            assertTrue(f.sim.combat.projectiles.get(0).returning);
            f.run(.5);
            assertTrue(f.sim.combat.projectiles.isEmpty());
            assertSame(weapon.owner, f.npc);
            assertEquals(f.npc.contents.size(), 1);
        }
    }
}
