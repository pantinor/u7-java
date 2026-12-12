package ultima7;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static org.testng.Assert.*;

public class EquipmentTest {
    private static final class Fixture {
        final CollisionTestWorld world=new CollisionTestWorld();
        final ObjectEntry avatar;
        final Inventory inventory;
        Fixture(){
            world.shape(1,true,false,1,1,4);
            for(int id=2;id<=8;id++){ShapeRecord record=world.shape(id,false,false,1,1,1);record.weight=1;}
            world.records.get(2).readyType=9; // Torso.
            world.records.get(3).readyType=3; // Weapon hand.
            world.records.get(4).readyType=18; // Both hands.
            world.records.get(5).readyType=8; // Other hand.
            world.records.get(6).readyType=0; // Head.
            world.records.get(7).readyType=19; // Gloves occupying both fingers.
            world.records.get(8).readyType=4; // Ring.
            avatar=world.object(1,10,10,0);avatar.npc=new NpcLoader.Npc(0,"Avatar",10,10,0,1,0,true,false,0,0);
            avatar.npc.properties[0]=18;inventory=new Inventory(world.records,avatar);
        }
        ObjectEntry item(int shape){ObjectEntry item=inventory.create(shape,0,0);assertTrue(inventory.transfer(item,avatar));return item;}
    }

    @Test public void replacingEquipmentKeepsThePreviousItemCarriedAndPreservesWeight(){
        Fixture f=new Fixture();ObjectEntry old=f.item(2),replacement=f.item(2);
        assertNull(f.inventory.ready(old,Equipment.Slot.TORSO));
        int weight=f.inventory.weight(f.avatar);
        assertNull(f.inventory.ready(replacement,Equipment.Slot.TORSO));
        assertEquals(old.inventorySlot,-1);assertSame(old.owner,f.avatar);
        assertEquals(replacement.inventorySlot,9);assertEquals(f.avatar.contents.size(),2);
        assertEquals(f.inventory.weight(f.avatar),weight);
        assertNull(f.inventory.ready(replacement,Equipment.Slot.TORSO));assertEquals(f.avatar.contents.size(),2);
    }

    @Test public void twoHandedWeaponsDisplaceBothHandsAndShieldDisplacesTwoHandedWeapon(){
        Fixture f=new Fixture();ObjectEntry sword=f.item(3),shield=f.item(5),bow=f.item(4);
        assertNull(f.inventory.ready(sword,Equipment.Slot.HAND));assertNull(f.inventory.ready(shield,Equipment.Slot.OTHER_HAND));
        assertNull(f.inventory.ready(bow,Equipment.Slot.HAND));
        assertEquals(sword.inventorySlot,-1);assertEquals(shield.inventorySlot,-1);
        assertNull(f.inventory.ready(shield,Equipment.Slot.OTHER_HAND));
        assertEquals(bow.inventorySlot,-1);assertEquals(shield.inventorySlot,8);
        assertFalse(Equipment.slots(bow,f.inventory.record(bow)).contains(Equipment.Slot.OTHER_HAND));
    }

    @Test public void ringsAndGlovesHonorTheirSharedSlots(){
        Fixture f=new Fixture();ObjectEntry ring=f.item(8),other=f.item(8),gloves=f.item(7);
        assertNull(f.inventory.ready(ring,Equipment.Slot.FINGER));assertNull(f.inventory.ready(other,Equipment.Slot.OTHER_FINGER));
        assertNull(f.inventory.ready(gloves,Equipment.Slot.FINGER));
        assertEquals(ring.inventorySlot,-1);assertEquals(other.inventorySlot,-1);
        assertNull(f.inventory.ready(other,Equipment.Slot.OTHER_FINGER));assertEquals(gloves.inventorySlot,-1);
    }

    @Test public void invalidReadyingDoesNotDisplaceAnythingAndNestedItemsMoveOutOfTheirBag(){
        Fixture f=new Fixture();ObjectEntry armour=f.item(2),helmet=f.item(6),bag=f.item(3);
        assertNull(f.inventory.ready(armour,Equipment.Slot.TORSO));
        assertNotNull(f.inventory.ready(helmet,Equipment.Slot.TORSO));assertEquals(armour.inventorySlot,9);
        assertTrue(f.inventory.transfer(helmet,bag));assertNull(f.inventory.ready(helmet,Equipment.Slot.HEAD));
        assertSame(helmet.owner,f.avatar);assertTrue(bag.contents.isEmpty());
        assertNull(f.inventory.unready(helmet));assertEquals(helmet.inventorySlot,-1);assertSame(helmet.owner,f.avatar);
    }

    @Test public void droppedEquipmentReturnsToTheMapAndCanBePickedUpAgain(){
        Fixture f=new Fixture();ObjectEntry item=f.item(2);assertNull(f.inventory.ready(item,Equipment.Slot.TORSO));
        assertNull(f.inventory.drop(item,f.world.collision,11,10,0));
        assertNull(item.owner);assertEquals(item.inventorySlot,-1);assertEquals(item.tz,0);
        assertSame(item.currentChunk,f.world.chunk(11,10));assertEquals(item.tx,11);
        assertFalse(f.avatar.contents.contains(item));assertNull(f.inventory.pickup(item));assertSame(item.owner,f.avatar);
    }

    @Test public void failedDropsLeaveEquipmentAndBagContentsUnchanged(){
        Fixture f=new Fixture();ObjectEntry bag=f.item(2),child=f.item(3);assertTrue(f.inventory.transfer(child,bag));
        assertNull(f.inventory.ready(bag,Equipment.Slot.TORSO));
        f.world.shape(9,true,false,1,1,7);f.world.object(9,11,10,0);
        assertNotNull(f.inventory.drop(bag,f.world.collision,11,10,0));assertSame(bag.owner,f.avatar);
        assertEquals(bag.inventorySlot,9);assertSame(child.owner,bag);assertNull(bag.currentChunk);
        assertNotNull(f.inventory.drop(bag,f.world.collision,-1,10,0));
    }

    @Test public void droppingOnATableUsesItsTopSurface(){
        Fixture f=new Fixture();ObjectEntry item=f.item(2);
        f.world.shape(9,true,false,1,1,3);f.world.object(9,11,10,0);
        assertNull(f.inventory.drop(item,f.world.collision,11,10,0));assertEquals(item.tz,3);
    }

    @Test public void equipmentTablesDecodeOriginalReadyArmorAndWeaponFields(){
        Fixture f=new Fixture();
        ByteBuffer ready=ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        ready.put((byte)1).putShort((short)2).put((byte)(5<<3));
        Equipment.read(ready.array(),9,f.world.records,0);assertEquals(f.world.records.get(2).readyType,9);
        ByteBuffer armour=ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN);
        armour.put((byte)1).putShort((short)2).put((byte)4);
        Equipment.read(armour.array(),10,f.world.records,1);assertEquals(f.world.records.get(2).armor,4);
        byte[] weapon=new byte[22];weapon[0]=1;weapon[1]=3;weapon[7]=7;
        Equipment.read(weapon,21,f.world.records,2);assertEquals(f.world.records.get(3).damage,7);
        assertEquals(Equipment.normalize(Equipment.fromBlackGate(4)),10,"BG neck maps to the internal amulet slot");
    }

    @Test public void protectionTracksReadyingReplacementUnreadyingAndDropping(){
        Fixture f=new Fixture();
        f.world.records.get(2).armor=3;f.world.records.get(6).armor=1;f.world.records.get(5).armor=2;
        ShapeRecord better=f.world.shape(9,false,false,1,1,1);better.weight=1;better.readyType=9;better.armor=5;
        ObjectEntry armour=f.item(2),helmet=f.item(6),shield=f.item(5),replacement=f.item(9);
        assertEquals(f.inventory.armorProtection(),0,"Carried armor gives no protection");
        assertNull(f.inventory.ready(armour,Equipment.Slot.TORSO));
        assertNull(f.inventory.ready(helmet,Equipment.Slot.HEAD));
        assertNull(f.inventory.ready(shield,Equipment.Slot.OTHER_HAND));
        assertEquals(f.inventory.armorProtection(),6);
        assertNull(f.inventory.ready(replacement,Equipment.Slot.TORSO));
        assertEquals(armour.inventorySlot,-1);assertEquals(f.inventory.armorProtection(),8,"Replaced armor is not counted");
        assertNull(f.inventory.unready(helmet));assertEquals(f.inventory.armorProtection(),7);
        assertNull(f.inventory.drop(shield,f.world.collision,11,10,0));assertEquals(f.inventory.armorProtection(),5);
    }

    @Test public void protectionExcludesPackedArmorStorageSlotsAndMissingArmorData(){
        Fixture f=new Fixture();
        f.world.records.get(3).readyType=1;f.world.records.get(3).armor=99;
        f.world.records.get(4).readyType=11;f.world.records.get(4).armor=99;
        f.world.records.get(2).armor=4;
        ObjectEntry bag=f.item(3),quiver=f.item(4),packedArmour=f.item(2),weapon=f.item(5);
        assertTrue(f.inventory.transfer(packedArmour,bag));
        assertNull(f.inventory.ready(bag,Equipment.Slot.BACKPACK));
        assertNull(f.inventory.ready(quiver,Equipment.Slot.QUIVER));
        assertNull(f.inventory.ready(weapon,Equipment.Slot.OTHER_HAND));
        assertEquals(f.inventory.armorProtection(),0,"Stored items and absent ARMOR.DAT entries add no protection");
    }
}
