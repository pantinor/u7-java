package ultima7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulation.State;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

final class CombatAI {

    static final int NEUTRAL = 0, GOOD = 1, EVIL = 2, CHAOTIC = 3;
    private static final int BERSERK = 3, FLEE = 7, MANUAL = 9;
    private static final int SIGHT = 20, PURSUIT = 24, PARTY_LEASH = 12;
    private final UsecodeWorld world;
    private final WorldCollision map;
    private final ObjectEntry avatar;
    private final List<ObjectEntry> nearby = new ArrayList<>();
    private final IdentityHashMap<ObjectEntry, ObjectEntry> claimed = new IdentityHashMap<>();
    private final Set<ObjectEntry> seekers = Collections.newSetFromMap(new IdentityHashMap<>());

    CombatAI(UsecodeWorld world, WorldCollision map, ObjectEntry avatar) {
        this.world = world;
        this.map = map;
        this.avatar = avatar;
    }

    static boolean enemies(int a, int b) {
        return a >= GOOD && a <= CHAOTIC && b >= GOOD && b <= CHAOTIC && a != b;
    }

    static int distance(ObjectEntry a, ObjectEntry b) {
        return Math.max(Math.abs(x(a) - x(b)), Math.abs(y(a) - y(b)));
    }

    void beginScan(List<State> states) {
        claimed.clear();
        seekers.clear();
        nearby.clear();
        if (world.hasCombatant(avatar)) {
            nearby.add(avatar);
        }
        for (State s : states) {
            if (s.active && world.hasCombatant(s.actor)
                    && (world.combatAlignment(s.actor) != NEUTRAL || world.oppressor(s.actor) != null)) {
                nearby.add(s.actor);
                if ((world.objectFlags(s.actor) & (1L << StatusEffects.CHARM)) != 0
                        || s.type == NpcSimulation.COMBAT || s.type == 29
                        || s.actor.npc.spawnEgg != null && (s.type == NpcSimulation.LOITER || s.type == 12)) {
                    seekers.add(s.actor);
                }
            }
        }
    }

    private MonsterData monster(ObjectEntry actor) {
        return map.record(actor.shapeIndex).monster;
    }

    boolean fleeing(ObjectEntry actor) {
        MonsterData info = monster(actor);
        return (info == null || !info.cannotDie && !info.stationary())
                && (actor.npc.attackMode == FLEE || actor.npc.attackMode != BERSERK && world.health(actor) < 3);
    }

    boolean valid(ObjectEntry actor, ObjectEntry target) {
        if (target == null || !world.canTakeCombatDamage(target)
                || target.hidden || (world.objectFlags(target) & (1L << 16)) != 0
                || !hostile(actor, target)
                || Math.abs(actor.tz - target.tz) > 2 || distance(actor, target) > PURSUIT) {
            return false;
        }
        if (world.isParty(actor) && distance(avatar, target) > PARTY_LEASH) {
            return false;
        }
        MonsterData info = monster(actor);
        return (world.objectFlags(target) & 1) == 0
                || info != null && (info.movement & MonsterData.SEE_INVISIBLE) != 0;
    }

    private boolean hostile(ObjectEntry actor, ObjectEntry target) {
        return enemies(world.combatAlignment(actor), world.combatAlignment(target))
                || world.oppressor(actor) == target
                || world.oppressor(target) == actor && seekers.contains(target) && !fleeing(target);
    }

    boolean initiates(ObjectEntry actor) {
        return seekers.contains(actor) || world.isParty(actor);
    }

    // A seated defender cannot close the distance. Ignore enemies outside its actual weapon range.
    ObjectEntry chooseFromDeck(ObjectEntry actor, ObjectEntry current, CombatSystem combat) {
        if (world.cannotAct(actor, false) || world.health(actor) <= 0 || actor.hidden) return null;
        if (world.casting(actor)) return valid(actor, current) ? current : null;
        if (world.scripted(actor)) return null;
        ObjectEntry best = null;
        int score = Integer.MAX_VALUE;
        for (ObjectEntry foe : nearby) {
            if (foe == actor || !seekers.contains(foe) || !valid(actor, foe) || world.health(foe) > 0 && world.asleep(foe)
                    || !combat.inReach(map, actor, foe)) continue;
            int cost = distance(actor, foe) + (world.health(foe) <= 0 ? PURSUIT + 1 : 0);
            if (cost < score || cost == score && foe == current) {
                best = foe;
                score = cost;
            }
        }
        return best;
    }

    ObjectEntry chooseAvatar(ObjectEntry current, ObjectEntry unreachable) {
        ObjectEntry best = null;
        int score = Integer.MAX_VALUE;
        for (ObjectEntry foe : nearby) {
            if (foe == avatar || foe == unreachable || !seekers.contains(foe) || !valid(avatar, foe)) continue;
            int d = distance(avatar, foe);
            boolean down = world.health(foe) <= 0;
            if (d > PARTY_LEASH || !down && world.asleep(foe) || !map.canSeeActor(avatar, foe, PARTY_LEASH)) continue;
            int cost = d + (down ? PARTY_LEASH + 1 : 0);
            if (cost < score || cost == score && foe == current) {
                best = foe;
                score = cost;
            }
        }
        return best;
    }

    ObjectEntry choose(State s, double now) {
        ObjectEntry actor = s.actor;
        if (!world.hasCombatant(actor) || world.health(actor) <= 0 || world.cannotAct(actor, false)
                || world.scripted(actor) || actor.hidden || actor.npc.attackMode == MANUAL
                || s.type == NpcSimulation.SLEEP
                || s.type == NpcSimulation.WAIT) {
            return null;
        }
        ObjectEntry aggressor = world.oppressor(actor);
        if (s.type == NpcSimulation.COMBAT && aggressor != null && valid(actor, aggressor)) return aggressor;
        if (world.combatAlignment(actor) == NEUTRAL) return null;
        boolean party = world.isParty(actor) && world.combatAlignment(actor) == GOOD;
        if (party && (s.type != NpcSimulation.FOLLOW || distance(actor, avatar) > PARTY_LEASH)) {
            return null;
        }

        if (!initiates(actor)) {
            return claimed.get(actor);
        }
        ObjectEntry best = null;
        int score = Integer.MAX_VALUE;
        for (ObjectEntry other : nearby) {
            if (party && !seekers.contains(other)) {
                continue;
            }
            if (other == actor || (other == s.unreachable && now < s.retryAt) || !valid(actor, other)) {
                continue;
            }
            int d = distance(actor, other);
            boolean current = other == s.opponent;
            boolean down = world.health(other) <= 0;
            if (!current && (d > SIGHT || !down && world.asleep(other))) {
                continue;
            }

            int cost = d - (current ? 2 : 0);
            if (!current && claimed.containsKey(other)) {
                cost += 16;
            }
            if (world.cannotAct(other, false) || other != avatar && fleeing(other)) {
                cost += 32;
            }

            if (best != null && down != (world.health(best) <= 0)) {
                if (down) {
                    continue;
                }
            } else if (cost > score || cost == score && best != null && best.npc.id <= other.npc.id) {
                continue;
            }
            if (!current && !map.canSeeActor(actor, other, SIGHT)) {
                continue;
            }
            best = other;
            score = cost;
        }
        if (best != null) {
            claimed.putIfAbsent(best, actor);
        }
        return best;
    }
}
