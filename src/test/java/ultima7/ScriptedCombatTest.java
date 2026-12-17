package ultima7;

import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class ScriptedCombatTest {
    private UsecodeScheduler scripts(Fixture f) throws Exception {
        for (int id : new int[]{270, 376, 432, 433, 522, 627, 629, 630, 702, 703, 704, 800, 914}) {
            f.data.shape(id, true, false, 1, 1, 1).frames = f.data.records.get(100).frames;
        }
        Equipment.load(GameDataLoader.STATIC_DIR, f.data.records);
        byte[] flags = new byte[2048];
        flags[0x3b] = 1;
        return new UsecodeScheduler(new Usecode(Path.of(TestGameData.directory(), "USECODE")),
                flags, f.world, f.data.collision, (o, s) -> fail("Unexpected prompt " + s.waiting()),
                line -> assertEquals(line, "Unlocked"));
    }

    private Fixture scene() {
        return new Fixture(15, 8, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]));
    }

    private ObjectEntry place(Fixture f, int shape, int x, int y) {
        ObjectEntry item = (ObjectEntry) f.world.intrinsic(0x24, new Object[]{shape}, f.avatar);
        assertEquals(f.world.intrinsic(0x26, new Object[]{List.of(x, y, 0)}, f.avatar), 1);
        return item;
    }

    @Test public void wandWaitsForAnimationAndNeverFiresAfterCancellation() throws Exception {
        for (int id : new int[]{629, 630}) try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            ObjectEntry wand = place(f, id, 9, 8);
            wand.quality = 2;
            Usecode.Session use = s.interact(wand);
            assertTrue(use.selectTarget(0));
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            for (int i = 1; i <= 8; i++) s.update(i * .12, 6);
            assertTrue(f.sim.combat.projectiles.isEmpty());
            assertEquals(wand.quality, 2);
            use = s.interact(wand);
            assertTrue(use.selectTarget(ItemInteraction.target(f.npc)));
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertTrue(f.sim.combat.projectiles.isEmpty());
            for (int i = 9; i <= 16; i++) s.update(i * .12, 6);
            assertEquals(f.sim.combat.projectiles.size(), 1);
            Projectile p = f.sim.combat.projectiles.get(0);
            assertEquals(wand.quality, 1);
            assertSame(p.target, f.npc);
            assertEquals(p.shot.weapon.num, id);
            f.run(.6);
            assertTrue(f.sim.combat.projectiles.isEmpty());
        }
    }

    @Test public void powderKegsChainAcrossChunksWithoutBreakingKeyedDoors() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            ObjectEntry first = place(f, 704, 14, 8), second = place(f, 704, 16, 8);
            ObjectEntry door = place(f, 270, 17, 8);
            door.quality = 12;
            int[] blasts = {0};
            f.sim.combat.onSound(id -> { if (id == 9) blasts[0]++; });
            Usecode.Session use = s.interact(first);
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertNull(first.currentChunk);
            assertNull(second.currentChunk);
            assertEquals(blasts[0], 2);
            assertNotNull(door.currentChunk);
            assertEquals(door.quality, 12);
            assertTrue(f.world.health(f.npc) < 18);
            assertEquals(f.world.health(f.avatar), 18);
        }
    }

    @Test public void cannonScriptConsumesSuppliesAndHitsAlongItsRay() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            ObjectEntry gun = place(f, 702, 10, 8), ball = place(f, 703, 10, 9), keg = place(f, 704, 10, 10);
            Usecode.Session use = s.interact(gun);
            assertEquals(use.waiting(), Usecode.Wait.TARGET, use.error());
            use.selectTarget(ItemInteraction.tile(25, 8, 0));
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertNull(keg.currentChunk);
            assertNull(ball.currentChunk);
            assertEquals(f.sim.combat.projectiles.size(), 1);
            Projectile p = f.sim.combat.projectiles.get(0);
            assertEquals(p.shot.sprite, 703);
            assertEquals(p.endX, 41);
            f.run(.6);
            assertTrue(f.sim.combat.projectiles.isEmpty());
            assertTrue(f.world.health(f.npc) < 18);
        }
    }

    @Test public void trappedChestUsesOriginalSuccessfulLockpickBranch() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            ObjectEntry picks = place(f, 627, 8, 9), chest = place(f, 522, 9, 8);
            chest.quality = 255;
            ObjectEntry loot = new ObjectEntry();
            loot.shapeIndex = 627;
            loot.owner = chest;
            chest.contents.add(loot);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 1, 60}, f.avatar);
            Usecode.Session use = s.interact(picks);
            use.selectTarget(ItemInteraction.target(chest));
            while (use.waiting() == Usecode.Wait.TEXT) use.advance();
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertEquals(chest.shapeIndex, 800);
            assertEquals(f.world.health(f.avatar), 18);
            f.run(.1);
            assertTrue(f.sim.scriptedCombat.quake > 0);
            assertTrue(f.world.health(f.avatar) < 18);
            assertNotNull(chest.currentChunk);
            assertSame(loot.owner, chest);
            assertTrue(chest.contents.contains(loot));
        }
    }

    @Test public void scheduledDamageDestructionAndScriptedDeath() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            s.schedule(f.npc, List.of(0x78, 3, 0), 1);
            s.update(.2, 6);
            assertEquals(f.world.health(f.npc), 15);
            f.world.intrinsic(0x71, new Object[]{f.npc, 2, 0}, f.avatar);
            assertEquals(f.world.health(f.npc), 13);
            ObjectEntry door = place(f, 376, 9, 10);
            f.world.intrinsic(0x61, new Object[]{0, 127, 3, door}, f.avatar);
            assertNotNull(door.currentChunk);
            f.world.intrinsic(0x61, new Object[]{0, 127, 0, door}, f.avatar);
            assertNull(door.currentChunk);
            f.world.intrinsic(0x49, new Object[]{f.npc}, f.avatar);
            assertTrue(f.world.isDead(f.npc));
            assertTrue(f.npc.defeated);
        }
    }

    @Test public void fieldsRespectHeightBurntOutFramesAndDamageImmunity() throws Exception {
        try (Fixture f = scene()) {
            f.data.shape(825, false, false, 1, 1, 1);
            f.data.shape(895, false, false, 1, 1, 1);
            f.data.object(825, 8, 8, 0);
            ObjectEntry fire = f.data.object(895, 8, 8, 1);
            f.run(.55);
            assertEquals(f.world.health(f.avatar), 18);
            fire.tz = 0;
            f.run(.55);
            assertTrue(f.world.health(f.avatar) >= 14 && f.world.health(f.avatar) <= 16);
            ObjectEntry armor = new ObjectEntry();
            armor.shapeIndex = 200;
            armor.owner = f.avatar;
            armor.inventorySlot = Equipment.Slot.HAND.id;
            f.avatar.contents.add(armor);
            f.data.shape(200, false, false, 1, 1, 1).armorImmunity = 2;
            int before = f.world.health(f.avatar);
            f.run(1);
            assertEquals(f.world.health(f.avatar), before);
        }
    }

    @Test public void weaponEventAutomaticallyTargetsTheStruckObject() {
        try (Fixture f = scene()) {
            byte[] code = UsecodeTest.function(100, 0, 0, "", new int[0],
                    0x1f, 0, 0, 0x1f, 3, 0, 0x38, 0x33, 0, 0, 0x39, 0x71, 0, 3, 0x25);
            UsecodeScheduler s = new UsecodeScheduler(new Usecode(code), new byte[8], f.world, f.data.collision,
                    (o, session) -> fail("Unexpected prompt"), line -> fail(line));
            f.world.weaponHit(f.npc, 100);
            s.update(.1, 6);
            assertEquals(f.world.health(f.npc), 15);
            assertEquals(f.world.health(f.avatar), 18);
        }
    }

    @Test public void scriptedFleeUsesExplicitOppressorEvenWhenNeutral() throws Exception {
        try (Fixture f = scene()) {
            scripts(f);
            f.world.intrinsic(0x1d, new Object[]{f.npc, 0}, f.avatar);
            f.world.intrinsic(0x4b, new Object[]{f.npc, 7}, f.avatar);
            f.world.intrinsic(0x4c, new Object[]{f.npc, f.avatar}, f.avatar);
            f.run(1);
            assertTrue(CombatAI.distance(f.avatar, f.npc) > 7);
            f.world.intrinsic(0x3f, new Object[]{f.npc}, f.avatar);
            assertTrue(f.npc.hidden);
            assertFalse(f.world.isDead(f.npc));
            assertFalse(f.world.hasCombatant(f.npc));
            assertTrue(f.data.collision.clearOfObjects(ActorMotion.x(f.npc), ActorMotion.y(f.npc), 0, 4, null));
        }
    }
}
