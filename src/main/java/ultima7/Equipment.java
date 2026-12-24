package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;

final class Equipment {

    enum Slot {
        HEAD(0, "Head"),
        BACKPACK(1, "Backpack"),
        BELT(2, "Belt"),
        HAND(3, "Weapon hand"),
        FINGER(4, "Left finger"),
        LEGS(5, "Legs"),
        FEET(6, "Feet"),
        OTHER_FINGER(7, "Right finger"),
        OTHER_HAND(8, "Other hand"),
        TORSO(9, "Torso"),
        NECK(10, "Neck"),
        QUIVER(11, "Quiver"),
        BACK_WEAPON(12, "Back weapon"),
        BACK_SHIELD(13, "Back shield"),
        EARS(14, "Ears"),
        CLOAK(15, "Cloak"),
        GLOVES(16, "Gloves"),
        USECODE(17, "Special");

        final int id;
        final String label;

        Slot(int id, String label) {
            this.id = id;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }

        static Slot of(int id) {
            for (Slot slot : values()) {
                if (slot.id == id) {
                    return slot;
                }
            }
            return null;
        }
    }

    static int fromBlackGate(int id) {
        int[] slots = {1, 3, 8, 2, 20, 9, 4, 7, 11, 0, 5, 6, 17, 15, 16, 22, 14, 13, 3, 12, 18, 19, 10, 21};
        return id >= 0 && id < slots.length ? slots[id] : -1;
    }

    static int normalize(int type) {
        return type == 18 ? 3 : type == 19 ? 4 : type == 20 ? 10 : type == 21 ? 2 : type;
    }

    static void load(Path directory, List<ShapeRecord> records) throws IOException {
        read(Files.readAllBytes(directory.resolve("READY.DAT")), 9, records, 0);
        read(Files.readAllBytes(directory.resolve("ARMOR.DAT")), 10, records, 1);
        read(Files.readAllBytes(directory.resolve("WEAPONS.DAT")), 21, records, 2);
        read(Files.readAllBytes(directory.resolve("AMMO.DAT")), 13, records, 3);
    }

    static void read(byte[] bytes, int size, List<ShapeRecord> records, int kind) {
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (!data.hasRemaining()) {
            throw new IllegalArgumentException("Empty equipment data");
        }
        int count = data.get() & 255;
        if (count == 255) {
            if (data.remaining() < 2) {
                throw new IllegalArgumentException("Truncated equipment count");
            }
            count = data.getShort() & 65535;
        }
        if (data.remaining() != count * size) {
            throw new IllegalArgumentException("Invalid equipment data length");
        }
        for (int n = 0; n < count; n++) {
            int start = data.position(), shape = data.getShort() & 65535;
            if (shape < records.size() && records.get(shape) != null) {
                ShapeRecord info = records.get(shape);
                if (kind == 0) {
                    int raw = data.get() & 255;
                    info.readyType = fromBlackGate(raw >>> 3);
                    info.readySpell = (raw & 1) != 0;
                } else if (kind == 1) {
                    info.armor = data.get() & 255;
                    info.armorImmunity = data.get(start + 4) & 255;
                } else if (kind == 3) {
                    info.ammunition = new Ammunition(data, start);
                } else {
                    info.damage = data.get(start + 6) & 255;
                    int flags = data.get(start + 7) & 255;
                    info.damageType = flags >> 4;
                    info.lucky = (flags & 1) != 0;
                    int range = data.get(start + 8) & 255;
                    info.autoHit = (range & 1) != 0;
                    info.weaponUse = (range >> 1) & 3;
                    info.weaponRange = range >> 3;
                    // Exploding and unblockable weapons add one each, each power adds two.
                    info.weaponBonus = Integer.bitCount(flags & 6) + 2 * Integer.bitCount(data.get(start + 11) & 255);
                    info.attackAnimation = data.get(start + 10) & 3;
                    info.attackSound = data.getShort(start + 15) - 1;
                    info.ammo = data.getShort(start + 2);
                    info.projectile = data.getShort(start + 4);
                    info.explodes = (flags & 2) != 0;
                    info.noBlocking = (flags & 4) != 0;
                    info.deleteDepleted = (flags & 8) != 0;
                    int missile = data.get(start + 9) & 255;
                    info.returns = (missile & 1) != 0;
                    info.rotation = missile >>> 4;
                    int speed = (data.get(start + 10) & 255) >>> 5;
                    info.missileSpeed = (missile & 12) != 0 ? 4 : speed == 0 ? 3 : speed < 3 ? 2 : 1;
                    info.weaponPowers = data.get(start + 11) & 255;
                    info.weaponUsecode = data.getShort(start + 13) & 0xffff;
                    info.noDamage = (info.weaponPowers & 128) != 0;
                }
            }
            data.position(start + size);
        }
    }

    static int preferred(ObjectEntry item, ShapeRecord info) {
        if (info == null || info.weight <= 0 || info.isNpc() || info.getShapeClass() == ShapeClass.HATCHABLE) {
            return -1;
        }
        if (item.shapeIndex == 801) {
            return 1;
        }
        if (item.shapeIndex == 802 || item.shapeIndex == 584) {
            return 2;
        }
        if (item.shapeIndex == 285) {
            return 15;
        }
        if (item.shapeIndex == 822) {
            return 5;
        }
        if (isShield(item.shapeIndex)) {
            return 8;
        }
        return normalize(info.readyType < 0 ? 3 : info.readyType);
    }

    static List<Slot> slots(ObjectEntry item, ShapeRecord info) {
        List<Slot> result = new ArrayList<>();
        Slot primary = Slot.of(preferred(item, info));
        if (primary == null) {
            return result;
        }
        result.add(primary);
        if (primary == Slot.FINGER && info.readyType != 19) {
            result.add(Slot.OTHER_FINGER);
        } else if (primary == Slot.HAND && info.readyType != 18) {
            result.add(Slot.OTHER_HAND);
        } else if (primary == Slot.OTHER_HAND) {
            result.add(Slot.HAND);
        }
        if (info.readyType == 18) {
            result.add(Slot.BACK_WEAPON);
        }
        if (info.readySpell && !result.contains(Slot.BELT)) {
            result.add(Slot.BELT);
        }
        return result;
    }

    static int occupied(ObjectEntry item, ShapeRecord info) {
        int slot = item.inventorySlot;
        if (slot < 0) {
            return 0;
        }
        int mask = 1 << slot;
        if (info != null) {
            if (info.readyType == 18 && slot == 3) {
                mask |= 1 << 8;
            }
            if (info.readyType == 19 && slot == 4) {
                mask |= 1 << 7 | 1 << 16;
            }
            if (info.readyType == 20 && slot == 10) {
                mask |= 1 << 15;
            }
            if (info.readyType == 21 && slot == 2) {
                mask |= 1 << 12 | 1 << 13;
            }
        }
        return mask;
    }

    static int occupied(ObjectEntry item, ShapeRecord info, Slot slot) {
        int previous = item.inventorySlot;
        try {
            item.inventorySlot = slot.id;
            return occupied(item, info);
        } finally {
            item.inventorySlot = previous;
        }
    }

    static void initialize(ObjectEntry actor, List<ShapeRecord> records) {
        int occupied = 0;
        for (ObjectEntry item : actor.contents) {
            if (item.inventorySlot >= 0) {
                occupied |= occupied(item, item.shapeIndex < records.size() ? records.get(item.shapeIndex) : null);
            }
        }
        for (ObjectEntry item : actor.contents) {
            if (item.inventorySlot >= 0 || item.shapeIndex >= records.size()) {
                continue;
            }
            ShapeRecord info = records.get(item.shapeIndex);
            // Unlisted loose objects stay carried; original root garments/bags are readied.
            if (info == null || info.readyType < 0 && item.shapeIndex != 801) {
                continue;
            }
            Slot slot = Slot.of(preferred(item, info));
            if (slot == null) {
                continue;
            }
            int mask = occupied(item, info, slot);
            if ((occupied & mask) == 0) {
                item.inventorySlot = slot.id;
                occupied |= mask;
            }
        }
    }

    private static boolean isShield(int shape) {
        return shape == 543 || shape == 545 || shape == 572 || shape == 578 || shape == 609 || shape == 663;
    }
}
