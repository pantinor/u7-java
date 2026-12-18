package ultima7;

import java.util.List;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

/** Read-only shot selection. Only release() changes the shooter's inventory. */
final class RangedAttack {
    private final Inventory inventory;
    private final ObjectEntry source;
    final ShapeRecord weapon;
    final Ammunition ammo;
    final int sprite, cost, range, bonus;
    final boolean returning, unblockable, explosive;

    static RangedAttack select(Inventory inventory, ObjectEntry actor, ObjectEntry hand,
            ShapeRecord weapon, int strength, int combat, int distance) {
        if (weapon == null || weapon.weaponUse == 0
                || weapon.weaponUse != 3 && distance <= weapon.weaponRange) return null;
        ShapeRecord projectile = weapon.projectile >= 0 && weapon.projectile < inventory.records.size()
                ? inventory.records.get(weapon.projectile) : null;
        int cost = projectile != null && projectile.readyType == 22 ? 3 : 1; // BG triple bolts
        ObjectEntry source = hand;
        if (weapon.ammo >= 0) {
            source = findAmmo(inventory, actor, weapon.ammo, cost);
            if (source == null) return null;
        } else if (weapon.ammo == -2 && (hand == null || hand.quality <= 0)
                || weapon.ammo == -3 && hand == null) {
            return null;
        }
        ShapeRecord missile = weapon.ammo >= 0 ? inventory.record(source) : weapon;
        return new RangedAttack(inventory, source, weapon, missile, cost, strength, combat, distance);
    }

    private static ObjectEntry findAmmo(Inventory inventory, ObjectEntry actor, int family, int cost) {
        for (ObjectEntry item : actor.contents) {
            if (item.inventorySlot == Equipment.Slot.QUIVER.id && matches(inventory, item, family, cost)) return item;
        }
        for (ObjectEntry item : inventory.find(List.of(actor), -1, -1, -1)) {
            if (!inventory.insideLocked(item.owner) && matches(inventory, item, family, cost)) return item;
        }
        return null;
    }

    private static boolean matches(Inventory inventory, ObjectEntry item, int family, int cost) {
        ShapeRecord shape = inventory.record(item);
        return shape != null && (shape.num == family || shape.ammunition != null && shape.ammunition.family == family)
                && inventory.quantity(item) >= cost;
    }

    private RangedAttack(Inventory inventory, ObjectEntry source, ShapeRecord weapon, ShapeRecord missile,
            int cost, int strength, int combat, int distance) {
        this.inventory = inventory;
        this.source = source;
        this.weapon = weapon;
        this.cost = cost;
        ammo = missile.ammunition;
        int shape = weapon.projectile == -3 ? weapon.num : weapon.projectile;
        if (ammo != null && ammo.sprite == -3) shape = missile.num;
        else if (ammo != null && ammo.sprite >= 0 && ammo.sprite != ammo.family) shape = ammo.sprite;
        sprite = shape;
        returning = weapon.returns || ammo != null && ammo.returns;
        unblockable = weapon.noBlocking || ammo != null && ammo.noBlocking;
        explosive = weapon.explodes || ammo != null && ammo.explodes;
        int thrown = Math.min(strength, combat) * (weapon.weaponUse == 2 ? 2 : 1);
        range = weapon.weaponUse == 3 ? Math.max(1, weapon.weaponRange)
                : Math.min(31, Math.max(weapon.weaponRange, thrown));
        bonus = 6 + (ammo != null && ammo.lucky ? 3 : 0)
                - (weapon.weaponUse == 1 ? distance : weapon.weaponUse == 2 ? distance / 2 : 0);
    }

    // Scripted shots provide the exact missile and handle their own ammunition.
    RangedAttack(ShapeRecord weapon, Ammunition ammo, int sprite) {
        this.weapon = weapon;
        this.ammo = ammo;
        this.sprite = sprite;
        inventory = null;
        source = null;
        cost = bonus = 0;
        range = 31;
        returning = false;
        explosive = weapon.explodes || ammo != null && ammo.explodes;
        unblockable = weapon.noBlocking || ammo != null && ammo.noBlocking;
    }

    void readyAmmo() {
        if (inventory != null && weapon.ammo >= 0 && source != null && source.inventorySlot != Equipment.Slot.QUIVER.id) {
            inventory.ready(source, Equipment.Slot.QUIVER);
        }
    }

    ObjectEntry release() {
        if (cost == 0) return null;
        if (weapon.ammo == -1 || returning) return null;
        if (weapon.ammo == -2) {
            if (--source.quality == 0 && weapon.deleteDepleted) Inventory.detach(source);
            return null;
        }
        int remaining = inventory.quantity(source) - cost;
        if (remaining == 0) {
            Inventory.detach(source);
            return source;
        }
        inventory.setQuantity(source, remaining);
        return inventory.create(source.shapeIndex, cost, 0);
    }

    void land(ObjectEntry item, WorldCollision map, int x, int y, int z, boolean hit) {
        if (item == null || explosive) return;
        int drop = ammo == null ? 0 : ammo.drop;
        if (drop == 2 || !hit && drop != 1) inventory.landProjectile(item, map, x, y, z);
    }
}
