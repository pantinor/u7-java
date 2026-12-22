package ultima7;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;
import static ultima7.Usecode.integer;

final class ScriptedCombat {

    private static final int KEG = 704;
    private final NpcSimulation simulation;
    private final CombatSystem combat;
    private final UsecodeWorld world;
    private final WorldCollision map;
    private final IdentityHashMap<ObjectEntry, Aim> pending = new IdentityHashMap<>();
    private final ArrayDeque<Blast> blasts = new ArrayDeque<>();
    private boolean exploding;
    float flash, quake;
    private double fieldTimer;
    private final java.util.Random random = new java.util.Random();

    ScriptedCombat(NpcSimulation simulation, UsecodeWorld world, WorldCollision map) {
        this.simulation = simulation;
        combat = simulation.combat;
        this.world = world;
        this.map = map;
    }

    private static final class Aim {

        ObjectEntry target, source;
        int weapon, tx, ty, tz;
    }

    // set_to_attack only prepares the attack. The animation releases it at opcode 0x7a.
    boolean prepare(ObjectEntry actor, Object ref, int weapon, ObjectEntry caller) {
        if (!world.hasCombatant(actor) || !weapon(weapon)) {
            return false;
        }
        Aim aim = new Aim();
        aim.weapon = weapon;
        if (map.record(weapon).ammo == -2) {
            if (caller != null && caller.shapeIndex == weapon && caller.npc == null) {
                aim.source = caller;
            } else {
                for (ObjectEntry item : actor.contents) {
                    if (item.shapeIndex == weapon && item.inventorySlot == Equipment.Slot.HAND.id) {
                        aim.source = item;
                    }
                }
            }
            if (aim.source == null || aim.source.quality <= 0) {
                return false;
            }
        }
        aim.target = world.actor(ref);
        if (aim.target == null) {
            if (!(ref instanceof List)) {
                return false;
            }
            List<?> tile = (List<?>) ref;
            if (tile.size() < 3) {
                return false;
            }
            aim.tx = integer(tile.get(1));
            aim.ty = integer(tile.get(2));
            aim.tz = tile.size() > 3 ? integer(tile.get(3)) : 0;
            if (aim.tx < 0 || aim.ty < 0 || aim.tz < 0 || aim.tz > 15
                    || map.chunkAt(aim.tx / 16, aim.ty / 16) == null) {
                return false;
            }
        }
        pending.put(actor, aim);
        return true;
    }

    void capture(ObjectEntry actor, SaveGame.ActorState saved, java.util.BitSet visited) {
        Aim aim = pending.get(actor);
        if (aim != null && (aim.target == null || visited.get(aim.target.objectId))
                && (aim.source == null || visited.get(aim.source.objectId))) {
            saved.aim = new int[]{aim.weapon, SaveGame.id(aim.target, visited), aim.tx, aim.ty, aim.tz,
                SaveGame.id(aim.source, visited)};
        }
    }

    void restore(ObjectEntry actor, SaveGame.ActorState saved, SaveGame save) {
        int[] a = saved.aim;
        if (a == null) {
            return;
        }
        SaveGame.require(a.length == 6, "Invalid scripted attack");
        prepare(actor, a[1] == 0 ? ItemInteraction.tile(a[2], a[3], a[4]) : save.object(a[1]), a[0], save.object(a[5]));
    }

    void cancel(ObjectEntry actor) {
        pending.remove(actor);
    }

    void release(ObjectEntry actor) {
        Aim aim = pending.remove(actor);
        if (aim == null || !world.hasCombatant(actor) || world.cannotAct(actor, false)) {
            return;
        }
        if (aim.source != null && (aim.source.quality <= 0 || aim.source.shapeIndex != aim.weapon
                || aim.source.currentChunk == null && aim.source.owner == null)) {
            return;
        }
        int tx = aim.target == null ? aim.tx : x(aim.target);
        int ty = aim.target == null ? aim.ty : y(aim.target);
        ShapeRecord info = map.record(aim.weapon);
        if (Math.max(Math.abs(x(actor) - tx), Math.abs(y(actor) - ty)) > info.weaponRange) {
            return;
        }
        boolean fired = aim.target != null ? attack(actor, aim.target, aim.weapon)
                : launch(actor, null, tx, ty, aim.tz, aim.weapon, -1, -1, -1);
        if (fired && aim.source != null && --aim.source.quality == 0 && info.deleteDepleted) {
            world.remove(aim.source);
        }
    }

    private boolean weapon(int id) {
        return map.record(id) != null && map.record(id).damage >= 0;
    }

    boolean attack(ObjectEntry from, ObjectEntry target, int id) {
        if (from == null || from.currentChunk == null || target == null || target.currentChunk == null
                || !weapon(id) || from.npc != null && !world.hasCombatant(from)) {
            return false;
        }
        return launch(from, target, x(target), y(target), target.tz, id, -1, -1, -1);
    }

    boolean fireTrap(ObjectEntry egg, ObjectEntry avatar) {
        int id = egg.egg.data1 & 1023, dir = egg.egg.data2 & 255;
        if (!weapon(id) || dir > 8) {
            return false;
        }
        ShapeRecord info = map.record(id);
        int sprite = info.projectile == -3 ? id : info.projectile;
        if (info.ammunition != null && info.ammunition.sprite != info.ammunition.family
                && info.ammunition.sprite != -1) {
            sprite = info.ammunition.sprite == -3 ? id : info.ammunition.sprite;
        }
        if (sprite <= 0) {
            sprite = 856;
        }
        // Black Gate uses direction 8 for the Avatar and a higher attack score.
        if (dir == 8) {
            // A remote button can fire launchers beyond the weapon's proximity range.
            return world.canTakeCombatDamage(avatar) && map.canSeeActor(egg, avatar, CombatAI.distance(egg, avatar))
                    && launch(egg, avatar, x(avatar), y(avatar), avatar.tz, id, id, sprite, 60);
        }
        for (Direction d : Direction.values()) {
            if (d.compassIndex == dir) {
                int range = Math.max(1, info.weaponRange);
                return launch(egg, null, x(egg) + d.dx * range, y(egg) + d.dy * range, egg.tz, id, id, sprite, 25);
            }
        }
        return false;
    }

    void fire(ObjectEntry from, int dir, int sprite, int accuracy, int weapon, int ammo) {
        if (from == null || from.currentChunk == null || !weapon(weapon)) {
            return;
        }
        for (Direction d : Direction.values()) {
            if (d.compassIndex == (dir & 7)) {
                launch(from, null, x(from) + d.dx * 31, y(from) + d.dy * 31, from.tz,
                        weapon, ammo, sprite, accuracy);
                return;
            }
        }
    }

    private boolean launch(ObjectEntry from, ObjectEntry target, int tx, int ty, int tz,
            int weapon, int ammo, int sprite, int accuracy) {
        ShapeRecord info = map.record(weapon);
        CombatResolver.Stats actor = from.npc == null ? null : world.combatStats(from);
        ShapeRecord ammunition = map.record(ammo);
        RangedAttack shot = new RangedAttack(info, ammunition == null ? null : ammunition.ammunition,
                sprite >= 0 ? sprite : info.projectile == -3 ? weapon : info.projectile);
        CombatResolver.Stats attack = new CombatResolver.Stats(actor, shot,
                accuracy >= 0 ? accuracy : actor == null ? 0 : actor.combat + 6);
        if (weapon == KEG && target != null) {
            if (from == target && target.shapeIndex == KEG) {
                // The lockpick script ignites a temporary keg, then unlocks the chest.
                // Resolve its zero-distance impact on the next combat tick, after Usecode returns.
                combat.projectiles.add(new Projectile(map, from, target, attack));
                world.remove(target);
                return true;
            }
            if (target.shapeIndex == KEG) {
                world.remove(target);
            }
            explode(from, attack, tx, ty, tz);
            return true;
        }
        if (info.weaponUse == 0 && sprite < 0 && target != null) {
            if (target.npc == null) {
                hitObject(from, target, attack);
            } else if (world.canTakeCombatDamage(target)) {
                combat.impact(from, target, attack);
            }
            return true;
        }
        combat.playSound(info.attackSound);
        Projectile p = new Projectile(map, from, target, attack);
        if (target == null) {
            p.aimAt(tx, ty, tz);
        }
        combat.projectiles.add(p);
        return true;
    }

    void hitObject(ObjectEntry from, ObjectEntry target, CombatResolver.Stats attack) {
        if (target.shapeIndex == KEG && attack.usecode == SpellCatalog.BASE + SpellCatalog.IGNITE) {
            // Ignite lights the powder on impact regardless of the caster's Strength.
            attack(world.hasCombatant(from) ? from : target, target, KEG);
            return;
        }
        int amount = combat.damage(attack.strength, attack.points, attack.type, target);
        damageObject(from, target, amount, attack.type);
        world.weaponHit(from, target, attack.usecode);
    }

    int damage(ObjectEntry target, int base, int amount, int type, boolean roll) {
        if (target == null || target.currentChunk == null || amount <= 0) {
            return 0;
        }
        if (target.npc != null && !world.canTakeCombatDamage(target)) {
            return 0;
        }
        if (roll) {
            amount = combat.damage(base, amount, type, target);
        }
        if (target.npc == null) {
            return damageObject(null, target, amount, type);
        }
        if (!roll) {
            amount = CombatResolver.adjust(world.combatStats(target), amount, type);
        }
        int lost = world.applyCombatDamage(null, target, amount, type);
        simulation.pauseAfterImpact(target);
        return lost;
    }

    // BG shape_info effective_hps. A keyed door's quality is never a durability counter.
    private int hp(ObjectEntry item) {
        int f = item.frameIndex & 31;
        switch (item.shapeIndex) {
            case KEG:
                return item.quality == 0 ? 4 : 0;
            case 522:
                return item.quality == 0 || item.quality == 255 ? 4 : 0;
            case 270:
            case 376:
                return item.quality == 0 && f <= 18 && f % 8 <= 2 ? 6 : 0;
            case 432:
            case 433:
                return item.quality == 0 && f <= 6 && f % 4 <= 2 ? 6 : 0;
            default:
                ShapeRecord info = map.record(item.shapeIndex);
                return info != null && (info.getShapeClass() == 4 || info.getShapeClass() == Shapes.container)
                        ? item.quality : 0;
        }
    }

    private int damageObject(ObjectEntry from, ObjectEntry item, int amount, int type) {
        if (item.currentChunk == null || item.corpse || item.egg != null || type == 3 || type == 4 || amount <= 0) {
            return 0;
        }
        int hp = hp(item);
        if (hp <= 0) {
            return 0;
        }
        if (item.shapeIndex == KEG && (type == 1 || amount >= hp)) {
            attack(from == null || from.currentChunk == null ? item : from, item, KEG);
        } else if (amount >= hp) {
            world.destroy(item);
        } else if (item.shapeIndex != KEG && item.shapeIndex != 522 && DoorInteraction.pairedShape(item.shapeIndex) < 0) {
            item.quality = hp - amount;
        }
        return Math.min(amount, hp);
    }

    private static final class Blast {

        ObjectEntry from;
        CombatResolver.Stats attack;
        int x, y, z;
    }

    boolean explode(ObjectEntry from, CombatResolver.Stats attack, int tx, int ty, int tz) {
        Blast b = new Blast();
        b.from = from;
        b.attack = attack;
        b.x = tx;
        b.y = ty;
        b.z = tz;
        blasts.add(b);
        if (exploding) {
            return false;
        }
        exploding = true;
        boolean paused = false;
        try {
            while (!blasts.isEmpty()) {
                b = blasts.remove();
                flash = Math.max(flash, .09f);
                quake = Math.max(quake, .22f);
                combat.playSound(9);
                for (ObjectEntry victim : world.actors()) {
                    if (world.canTakeCombatDamage(victim) && !victim.hidden && near(b, victim)) {
                        combat.impact(b.from, victim, b.attack);
                        paused |= simulation.pauseAfterImpact(victim);
                    }
                }
                for (int cx = Math.max(0, b.x - 2) / 16; cx <= (b.x + 2) / 16; cx++) {
                    for (int cy = Math.max(0, b.y - 2) / 16; cy <= (b.y + 2) / 16; cy++) {
                        Chunk chunk = map.chunkAt(cx, cy);
                        if (chunk == null) {
                            continue;
                        }
                        for (ObjectEntry item : new ArrayList<>(chunk.objects)) {
                            if (item.npc == null && near(b, item) && hp(item) > 0) {
                                hitObject(b.from, item, b.attack);
                            }
                        }
                    }
                }
            }
        } finally {
            exploding = false;
            blasts.clear();
        }
        return paused;
    }

    // Check only the active area. Snapshot candidates because fields can disappear on contact.
    void updateFields(double dt, ObjectEntry avatar) {
        fieldTimer -= dt;
        if (fieldTimer > 0 || avatar == null || avatar.currentChunk == null) {
            return;
        }
        fieldTimer = .5;
        for (ObjectEntry actor : world.actors()) {
            if (actor.hidden || !world.canTakeCombatDamage(actor) || CombatAI.distance(actor, avatar) > 32) {
                continue;
            }
            int ax = x(actor), ay = y(actor);
            for (int cy = ay / 16; cy <= (ay + 7) / 16; cy++) {
                for (int cx = ax / 16; cx <= (ax + 7) / 16; cx++) {
                    Chunk chunk = map.chunkAt(cx, cy);
                    if (chunk == null) {
                        continue;
                    }
                    List<ObjectEntry> fields = new ArrayList<>();
                    for (ObjectEntry o : chunk.objects) {
                        int id = o.shapeIndex;
                        if (id != 895 && id != 900 && id != 902 && id != 756 && id != 825) {
                            continue;
                        }
                        ShapeRecord shape = map.record(id);
                        int dx = x(o) - ax, dy = y(o) - ay;
                        if (o.tz == actor.tz && dx >= 0 && dx < shape.get3dXtiles(o.frameIndex)
                                && dy >= 0 && dy < shape.get3dYtiles(o.frameIndex)) {
                            fields.add(o);
                        }
                    }
                    for (ObjectEntry field : fields) {
                        if (!world.canTakeCombatDamage(actor)) {
                            break;
                        }
                        contact(actor, field);
                    }
                }
            }
        }
    }

    private void contact(ObjectEntry actor, ObjectEntry field) {
        int id = field.shapeIndex;
        if (id == 900 || id == 902) {
            int flag = id == 900 ? StatusEffects.POISON : 1;
            if ((world.objectFlags(actor) & 1L << flag) == 0 && random.nextBoolean()) {
                world.setFlag(actor, flag, true);
                if ((world.objectFlags(actor) & 1L << flag) != 0) {
                    world.remove(field);
                }
            }
            return;
        }
        if (id == 825 && field.frameIndex == 0) {
            return;
        }
        if (id == 756 && world.combatStats(actor).intelligence >= random.nextInt(40)) {
            return;
        }
        int amount = id == 756 ? 1 + random.nextInt(2) : 2 + random.nextInt(3);
        int lost = damage(actor, 0, amount, id == 756 ? 0 : 1, false);
        if (id != 756 && world.hasCombatant(actor) && world.health(actor) > 0 && world.asleep(actor)) {
            world.setFlag(actor, 1, false);
        }
        if (lost > 0) {
            combat.reportDamage(field, actor, lost);
        }
    }

    private boolean near(Blast b, ObjectEntry o) {
        return Math.abs(x(o) - b.x) <= 2 && Math.abs(y(o) - b.y) <= 2 && Math.abs(o.tz - b.z) <= 2;
    }
}
