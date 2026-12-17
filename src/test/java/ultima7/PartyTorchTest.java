package ultima7;

import java.nio.file.Path;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.Equipment.Slot;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class PartyTorchTest {
    private Fixture scene() {
        return new Fixture(10, 8, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]));
    }

    private UsecodeScheduler scripts(Fixture f) throws Exception {
        for (int id : new int[]{595, 701, 543, 801, 522, 604}) {
            GameData.ShapeRecord shape = f.data.shape(id, false, false, 1, 1, 1);
            shape.frames = f.data.records.get(100).frames;
            shape.weight = 1;
        }
        Equipment.load(GameDataLoader.STATIC_DIR, f.data.records);
        byte[] flags = new byte[2048];
        flags[0x3b] = 1;
        return new UsecodeScheduler(new Usecode(Path.of(TestGameData.directory(), "USECODE")),
                flags, f.world, f.data.collision, (o, s) -> fail("Unexpected prompt"), line -> {});
    }

    private ObjectEntry give(Inventory inv, int id, int fuel, Slot slot) {
        ObjectEntry item = inv.create(id, fuel, 0);
        assertTrue(inv.transfer(item, inv.holder));
        if (slot != null) item.inventorySlot = slot.id;
        return item;
    }

    @Test public void togglingStowsShieldAndReplacesSpentTorch() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            Inventory inv = f.world.inventoryFor(f.avatar);
            ObjectEntry weapon = give(inv, 604, 0, Slot.HAND);
            ObjectEntry shield = give(inv, 543, 0, Slot.OTHER_HAND);
            ObjectEntry first = give(inv, 595, 1, null);
            ObjectEntry second = give(inv, 595, 4, null);
            assertEquals(s.partyTorch.toggle(), "Torch lit.");
            assertEquals(first.inventorySlot, Slot.OTHER_HAND.id);
            assertEquals(shield.inventorySlot, -1);
            s.update(5, 12);
            assertEquals(first.quality, 255);
            assertNull(first.owner);
            assertNotNull(first.currentChunk);
            assertTrue(CombatAI.distance(first, f.avatar) <= 2);
            assertEquals(first.inventorySlot, -1);
            assertEquals(second.shapeIndex, Inventory.LIT_TORCH);
            assertEquals(s.partyTorch.remaining(), 1);
            assertEquals(s.partyTorch.toggle(), "Torch extinguished.");
            assertEquals(shield.inventorySlot, Slot.OTHER_HAND.id);
            assertEquals(weapon.inventorySlot, Slot.HAND.id);
            assertEquals(second.inventorySlot, -1);
            assertFalse(s.partyTorch.active());
        }
    }

    @Test public void freshTorchKeepsFuelWhenExtinguishedAndDropsOnlyOnBurnout() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            Inventory inv = f.world.inventoryFor(f.avatar);
            ObjectEntry torch = give(inv, Inventory.TORCH, 0, null);
            s.partyTorch.toggle();
            int fuel = torch.quality;
            assertTrue(fuel >= 30 && fuel <= 60);
            s.update(4.99, 12);
            assertEquals(torch.quality, fuel);
            s.update(5, 12);
            assertEquals(torch.quality, fuel - 1);
            s.partyTorch.toggle();
            assertSame(torch.owner, f.avatar);
            assertEquals(torch.quality, fuel - 1);
            assertNull(torch.currentChunk);
        }
    }

    @Test public void noGroundLeavesSpentTorchInPackAndRestoresShield() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            Inventory inv = f.world.inventoryFor(f.avatar);
            give(inv, 604, 0, Slot.HAND);
            ObjectEntry shield = give(inv, 543, 0, Slot.OTHER_HAND);
            ObjectEntry torch = give(inv, Inventory.TORCH, 1, null);
            f.data.shape(9, false, true, 1, 1, 0);
            for (int x = 6; x <= 10; x++) for (int y = 6; y <= 10; y++) f.data.terrain(x, y, 9);
            s.partyTorch.toggle();
            s.update(5, 12);
            assertEquals(torch.quality, 255);
            assertSame(torch.owner, f.avatar);
            assertEquals(torch.inventorySlot, -1);
            assertEquals(shield.inventorySlot, Slot.OTHER_HAND.id);
            assertFalse(s.partyTorch.active());
        }
    }

    @Test public void skipsLockedBagsAndTwoHandedWeapons() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            Inventory inv = f.world.inventoryFor(f.avatar);
            ObjectEntry weapon = give(inv, 604, 0, Slot.HAND);
            inv.record(weapon).readyType = 18;
            ObjectEntry chest = give(inv, 522, 0, null);
            ObjectEntry torch = give(inv, 595, 5, null);
            assertTrue(inv.transfer(torch, chest));
            assertEquals(s.partyTorch.remaining(), 0);
            assertFalse(s.partyTorch.toggle().equals("Torch lit."));
            assertTrue(inv.transfer(torch, f.avatar));
            assertFalse(s.partyTorch.toggle().equals("Torch lit."));
            f.world.setFlag(f.npc, 6, true);
            assertEquals(s.partyTorch.toggle(), "Torch lit.");
            assertSame(torch.owner, f.npc);
            assertEquals(weapon.inventorySlot, Slot.HAND.id);
            s.partyTorch.toggle();
            assertEquals(torch.inventorySlot, -1);
        }
    }

    @Test public void manualChangeWinsOverAutomaticRestore() throws Exception {
        try (Fixture f = scene()) {
            UsecodeScheduler s = scripts(f);
            Inventory inv = f.world.inventoryFor(f.avatar);
            give(inv, 604, 0, Slot.HAND);
            ObjectEntry old = give(inv, 543, 0, Slot.OTHER_HAND);
            ObjectEntry replacement = give(inv, 543, 0, null);
            give(inv, 595, 3, null);
            assertEquals(s.partyTorch.toggle(), "Torch lit.");
            assertNull(inv.ready(replacement, Slot.OTHER_HAND));
            s.update(.1, 12);
            assertFalse(s.partyTorch.active());
            assertEquals(replacement.inventorySlot, Slot.OTHER_HAND.id);
            assertEquals(old.inventorySlot, -1);
        }
    }
}
