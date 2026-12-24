package ultima7;

import java.util.Random;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;

final class CombatResolver {

    private static final int LIGHTNING = 3, ETHEREAL = 4, SONIC = 5;
    private final Random random;

    CombatResolver(Random random) {
        this.random = random;
    }

    static final class Stats {

        final int strength, dexterity, intelligence, combat, defense, armor, immunity, vulnerability;
        final int points, type, powers, powerImmunity, health, usecode;
        final RangedAttack shot;
        final int reach;
        final boolean protectedActor, human;
        final int animation, attackSound, hitSound;
        final boolean lucky, autoHit, canAct;

        Stats(UsecodeWorld world, Inventory inventory, ObjectEntry actor, int distance) {
            int[] p = world.actorProperties(actor);
            long flags = world.objectFlags(actor);
            boolean charmed = (flags & (1L << 2)) != 0;
            canAct = p[3] > 0 && !world.cannotAct(actor, false);
            strength = modified(p[0], flags);
            dexterity = canAct ? modified(p[1] - (charmed ? 1 : 0), flags) : 0;
            intelligence = world.isDead(actor) ? 1 : modified(p[2] - (charmed || world.asleep(actor) ? 1 : 0), flags);

            combat = canAct ? modified(Math.min(30, p[4]) - (charmed ? 1 : 0), flags) : 1;
            defense = combat + ((flags & (1L << 9)) != 0 ? 3 : 0);

            ShapeRecord body = inventory.record(actor);
            MonsterData monster = body == null ? null : body.monster;
            health = p[3];
            human = body != null && body.getShapeClass() == ShapeClass.HUMAN;
            protectedActor = (flags & (1L << StatusEffects.PROTECTION)) != 0;
            powerImmunity = monster == null ? 0 : monster.powerImmunity;
            int protection = monster == null ? 0 : monster.armor;
            int immune = monster == null ? 0 : monster.cannotDie ? -1 : monster.immune;
            vulnerability = monster == null ? 0 : monster.vulnerable;
            ShapeRecord attack = null;
            ObjectEntry hand = null;

            for (ObjectEntry item : actor.contents) {
                if (item.owner != actor || Equipment.Slot.of(item.inventorySlot) == null) {
                    continue;
                }
                ShapeRecord info = inventory.record(item);
                if (info == null) {
                    continue;
                }
                protection += Math.max(0, info.armor);
                immune |= info.armorImmunity;
                if (item.inventorySlot == Equipment.Slot.HAND.id && info.damage >= 0) {
                    attack = info;
                    hand = item;
                }
            }
            armor = protection;
            immunity = immune;
            boolean spawned = actor.npc.generated();
            if (attack == null && spawned && body != null && body.damage >= 0) {
                attack = body;
            }
            shot = RangedAttack.select(inventory, actor, hand, attack, strength, combat, distance);
            if (attack != null && attack.weaponUse == 3 && shot == null) {
                // Out of ammunition. Close for an unarmed attack.
                attack = null;
            }
            int naturalReach = spawned && monster != null ? Math.max(1, monster.reach) : 1;
            reach = shot != null ? shot.range : attack == null ? naturalReach : Math.max(1, attack.weaponRange);
            usecode = attack == null ? 0 : attack.weaponUsecode;
            Ammunition ammo = shot == null ? null : shot.ammo;
            int natural = spawned && monster != null ? monster.damage : 1;
            animation = attack == null ? 2 : attack.attackAnimation + (attack.readyType == 18 ? 4 : 0);
            attackSound = attack != null && attack.attackSound >= 0 ? attack.attackSound
                    : monster != null && monster.attackSound >= 0 ? monster.attackSound : CombatSounds.SWING;
            hitSound = attack != null && attack.num == 604 ? CombatSounds.SPECIAL_HIT : CombatSounds.HIT;
            powers = (attack == null ? 0 : attack.weaponPowers) | (ammo == null ? 0 : ammo.powers);
            points = attack == null ? natural : attack.noDamage || (powers & 128) != 0
                    ? 0 : attack.damage + (ammo == null ? 0 : ammo.damage);
            type = ammo != null && ammo.type != 0 ? ammo.type : attack == null ? 0 : attack.damageType;
            lucky = attack != null && attack.lucky;
            // Explosions affect every combatant inside the blast, even on a missed shot.
            autoHit = attack != null && attack.autoHit || ammo != null && ammo.autoHit || shot != null && shot.explosive;
        }

        Stats(Stats attacker, RangedAttack missile, int accuracy) {
            ShapeRecord weapon = missile.weapon;
            Ammunition ammo = missile.ammo;
            shot = missile;
            strength = attacker == null ? 0 : attacker.strength;
            intelligence = attacker == null ? 0 : attacker.intelligence;
            combat = accuracy;
            dexterity = defense = armor = immunity = vulnerability = health = powerImmunity = animation = 0;
            human = protectedActor = false;
            canAct = true;
            reach = missile.range;
            usecode = weapon.weaponUsecode;
            attackSound = weapon.attackSound;
            hitSound = CombatSounds.HIT;
            powers = weapon.weaponPowers | (ammo == null ? 0 : ammo.powers);
            points = (powers & 128) != 0 ? 0 : weapon.damage + (ammo == null ? 0 : ammo.damage);
            type = ammo != null && ammo.type != 0 ? ammo.type : weapon.damageType;
            lucky = weapon.lucky;
            autoHit = missile.explosive || weapon.autoHit || ammo != null && ammo.autoHit;
        }

        private static int modified(int value, long flags) {
            if ((flags & (1L << 12)) != 0) {
                value += Math.min(value, 15);
            }
            if ((flags & (1L << 3)) != 0) {
                value -= 3;
            }
            return value;
        }
    }

    static final class Result {

        final int attack, defense, winningFaces, roll;
        final boolean hit;
        final int strengthRoll, pointsRoll, absorption, damage;

        Result(int attack, int defense, int roll, int strengthRoll, int pointsRoll, int absorption, int damage) {
            this.attack = attack;
            this.defense = defense;
            this.roll = roll;
            winningFaces = roll < 0 ? 30 : winningFaces(attack, defense);
            hit = roll < 0 || wins(roll, attack, defense);
            this.strengthRoll = strengthRoll;
            this.pointsRoll = pointsRoll;
            this.absorption = absorption;
            this.damage = damage;
        }

        @Override
        public String toString() {
            return "attack=" + attack + " defense=" + defense + " chance=" + winningFaces + "/30 roll="
                    + (roll < 0 ? "auto" : roll) + (hit ? " hit" : " miss") + " strength=" + strengthRoll
                    + " points=" + pointsRoll + " absorbed=" + absorption + " damage=" + damage;
        }
    }

    static boolean wins(int roll, int attack, int defense) {
        return roll == 29 || (roll != 0 && roll + attack - defense >= 14);
    }

    static int winningFaces(int attack, int defense) {
        return Math.max(1, Math.min(29, 16 + attack - defense));
    }

    enum Effect {
        POISON(8, StatusEffects.POISON, "Poisoned"),
        CURSE(4, StatusEffects.CURSE, "Cursed"),
        CHARM(2, StatusEffects.CHARM, "Charmed"),
        SLEEP(1, 1, "Asleep"),
        PARALYSIS(16, StatusEffects.PARALYSIS, "Paralyzed");

        final int mask, flag;
        final String label;

        static boolean immune(int immunities, int flag) {
            for (Effect effect : values()) {
                if (effect.flag == flag) return (immunities & effect.mask) != 0;
            }
            return false;
        }

        Effect(int mask, int flag, String label) {
            this.mask = mask;
            this.flag = flag;
            this.label = label;
        }
    }

    boolean effectSucceeds(Effect effect, Stats attacker, Stats defender) {
        int resistance = effect == Effect.POISON || effect == Effect.PARALYSIS
                ? defender.strength : defender.intelligence;
        return !defender.protectedActor && (defender.powerImmunity & effect.mask) == 0
                && wins(random.nextInt(30), attacker.points > 0 ? 16 : attacker.intelligence, resistance);
    }

    String applyPowers(UsecodeWorld world, ObjectEntry actor, ObjectEntry target,
            Stats a, Stats d, int damage) {
        if ((a.powers & 63) == 0 || d.protectedActor || damage == 0 && a.points > 0
                || world.isDead(target) || world.health(target) <= 0) return "";
        java.util.StringJoiner applied = new java.util.StringJoiner(", ");
        for (Effect effect : Effect.values()) {
            if ((a.powers & effect.mask) != 0 && effectSucceeds(effect, a, d)) {
                world.setFlag(target, effect.flag, true, actor.npc == null ? CombatAI.NEUTRAL : world.combatAlignment(actor));
                applied.add(effect.label);
            }
        }
        if ((a.powers & 32) != 0 && world.magebane(target)) {
            applied.add("Magebane");
        }
        return applied.toString();
    }

    private int die(int sides) {
        return sides <= 0 ? 0 : 1 + random.nextInt(sides);
    }

    Result resolve(Stats a, Stats d) {
        if (!a.canAct) {
            throw new IllegalStateException("Actor cannot act");
        }
        int attack = a.combat + (a.lucky ? 3 : 0) + (a.shot == null ? 0 : a.shot.bonus);
        int roll = a.autoHit ? -1 : random.nextInt(30);
        if (!a.autoHit && !wins(roll, attack, d.defense)) {
            return new Result(attack, d.defense, roll, 0, 0, 0, 0);
        }

        // Original BG drain (combwpn.cpp) targets human shapes only.
        if (a.points == 0) {
            int drain = (a.powers & 64) != 0 && d.human && !d.protectedActor && d.health > 0
                    ? random.nextInt(d.health + 1) : 0;
            return new Result(attack, d.defense, roll, 0, 0, 0, drain);
        }
        return damage(a.strength, a.points, a.type, d, attack, roll);
    }

    Result damage(int base, int amount, int type, Stats d, int attack, int roll) {
        boolean fixed = amount >= 127;
        int strength = fixed || type == LIGHTNING ? 0 : die(base / 3);
        int points = fixed ? 127 : die(amount);
        boolean bypass = fixed || type == LIGHTNING || type == ETHEREAL || type == SONIC;
        int absorbed = bypass || d == null ? 0 : die(d.armor);
        int damage = Math.max(0, strength + points - absorbed);
        if (d == null) return new Result(attack, 0, roll, strength, points, absorbed, damage);
        if (damage == 0 && !d.canAct) {
            damage = die(base / 3);
        }
        return new Result(attack, d.defense, roll, strength, points, absorbed, adjust(d, damage, type));
    }

    static int adjust(Stats d, int damage, int type) {
        int mask = 1 << type;
        if ((d.immunity & mask) != 0) {
            damage = 0;
        } else if (damage < 127 && (d.vulnerability & mask) != 0) {
            damage *= 2;
        }
        return damage;
    }
}
