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
    static final String[] MODES = {"Nearest", "Weakest", "Strongest", "Berserk", "Protect",
        "Defend", "Flank", "Flee", "Random", "Manual"};
    static final int WEAKEST = 1, STRONGEST = 2, BERSERK = 3, PROTECT = 4, DEFEND = 5, FLANK = 6,
            FLEE = 7, RANDOM = 8, MANUAL = 9;
    private final java.util.Random random = new java.util.Random();
    private final IdentityHashMap<ObjectEntry, ObjectEntry> victims = new IdentityHashMap<>();
    private final Set<ObjectEntry> focused = Collections.newSetFromMap(new IdentityHashMap<>());
    private ObjectEntry guarded;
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
        victims.clear();
        focused.clear();
        guarded = avatar;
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
                if (world.isParty(s.actor) && world.combatAlignment(s.actor) == GOOD) {
                    if (s.actor.npc.guarded) guarded = s.actor;
                    if (s.opponent != null && s.actor.npc.attackMode != FLANK) focused.add(s.opponent);
                } else if (s.opponent != null) victims.put(s.actor, s.opponent);
                if ((world.objectFlags(s.actor) & (1L << StatusEffects.CHARM)) != 0
                        || s.type == NpcSimulation.COMBAT || s.type == 29
                        || s.actor.npc.generated() && (s.type == NpcSimulation.LOITER || s.type == 12)) {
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
        // A scripted grudge must not override a temporary change of allegiance.
        if (enemies(world.combatAlignment(actor), world.combatAlignment(target))) return true;
        if (((world.rawFlags(actor) | world.rawFlags(target)) & (1L << StatusEffects.CHARM)) != 0) return false;
        return world.oppressor(actor) == target
                || world.oppressor(target) == actor && seekers.contains(target) && !fleeing(target);
    }

    boolean initiates(ObjectEntry actor) {
        return seekers.contains(actor) || world.isParty(actor);
    }

    ObjectEntry chooseFromDeck(ObjectEntry actor, ObjectEntry current, CombatSystem combat) {
        return partyTarget(actor, current, null, combat);
    }

    ObjectEntry chooseAvatar(ObjectEntry current, ObjectEntry unreachable) {
        return partyTarget(avatar, current, unreachable, null);
    }

    private ObjectEntry partyTarget(ObjectEntry actor, ObjectEntry current, ObjectEntry unreachable, CombatSystem deck) {
        int mode = actor.npc.attackMode;
        if (mode == MANUAL || !world.hasCombatant(actor) || world.cannotAct(actor, false)
                || world.health(actor) <= 0 || world.combatAlignment(actor) != GOOD) return null;
        if (world.casting(actor)) return valid(actor, current) ? current : null;
        if (world.scripted(actor) || distance(actor, avatar) > PARTY_LEASH) return null;
        if (deck != null && fleeing(actor)) return null;
        boolean randomChoice = mode == RANDOM || mode == BERSERK && random.nextInt(3) == 0;
        ObjectEntry best = null;
        int score = Integer.MAX_VALUE;
        for (ObjectEntry foe : nearby) {
            if (!seekers.contains(foe) || foe == unreachable || foe == actor || !valid(actor, foe)) continue;
            int d = distance(actor, foe);
            boolean down = world.health(foe) <= 0;
            if (distance(avatar, foe) > PARTY_LEASH || d > SIGHT
                    || world.asleep(foe) && (actor == avatar || !down)) continue;
            if (deck != null && !combatReady(deck, actor, foe)) continue;
            if ((foe != current || actor == avatar) && !map.canSeeActor(actor, foe, SIGHT)) continue;
            if (!down && fleeing(foe) && mode != BERSERK && d > 5 && distance(avatar, foe) > 5) continue;
            int cost = d - (foe == current ? 2 : 0);
            if (randomChoice) cost = foe == current ? -1 : random.nextInt(32);
            else switch (mode) {
                case WEAKEST: cost += 32 * world.strength(foe); break;
                case STRONGEST: cost -= 32 * world.strength(foe); break;
                case PROTECT:
                    if (victims.get(foe) == guarded || world.oppressor(guarded) == foe) cost -= 64;
                    else cost += distance(guarded, foe);
                    break;
                case DEFEND:
                    if (victims.get(foe) == actor) cost -= 64;
                    else if (2 * world.health(actor) < world.strength(actor)) cost += 32 * world.strength(foe);
                    break;
                case FLANK:
                    if (focused.contains(foe)) cost -= 32;
                    break;
            }
            if (down) cost += 100000;
            if (cost < score || cost == score && foe == current) {
                best = foe;
                score = cost;
            }
        }
        if (best != null) {
            focused.add(best);
            claimed.putIfAbsent(best, actor);
        }
        return best;
    }

    ObjectEntry flankPartner(ObjectEntry actor, ObjectEntry foe) {
        if (actor.npc.attackMode != FLANK || actor != avatar && !world.isParty(actor)) return null;
        ObjectEntry ally = victims.get(foe);
        if (ally == null || ally == actor) ally = claimed.get(foe);
        return ally != null && ally != actor && (ally == avatar || world.isParty(ally)) ? ally : avatar != actor ? avatar : null;
    }

    private boolean combatReady(CombatSystem combat, ObjectEntry actor, ObjectEntry foe) {
        return combat.inReach(map, actor, foe)
                || actor.npc.autoAid && world.equippedBook(actor, false) != null
                || world.inventoryFor(actor).hasRangedOption(distance(actor, foe))
                && map.canSeeActor(actor, foe, SIGHT);
    }

    ObjectEntry choose(State s, double now) {
        ObjectEntry actor = s.actor;
        if (!world.hasCombatant(actor) || world.health(actor) <= 0 || world.cannotAct(actor, false)
                || actor.hidden || actor.npc.attackMode == MANUAL
                || s.type == NpcSimulation.SLEEP
                || s.type == NpcSimulation.WAIT && (world.rawFlags(actor) & (1L << StatusEffects.CHARM)) == 0) {
            return null;
        }
        if (world.isParty(actor) && world.combatAlignment(actor) == GOOD) {
            return s.type == NpcSimulation.FOLLOW
                    ? partyTarget(actor, s.opponent, now < s.retryAt ? s.unreachable : null, null) : null;
        }
        if (world.scripted(actor)) return null;
        ObjectEntry aggressor = world.oppressor(actor);
        if (s.type == NpcSimulation.COMBAT && aggressor != null && valid(actor, aggressor)) return aggressor;
        if (world.combatAlignment(actor) == NEUTRAL) return null;
        if (!initiates(actor)) {
            return claimed.get(actor);
        }
        ObjectEntry best = null;
        int score = Integer.MAX_VALUE;
        for (ObjectEntry other : nearby) {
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
            if (actor.npc.generated()) {
                switch (actor.npc.attackMode) {
                    case 1: cost += 64 * world.strength(other); break;
                    case 2: cost -= 64 * world.strength(other); break;
                    case 5:
                        if (2 * world.health(actor) < world.strength(actor)) cost += 64 * world.strength(other);
                        break;
                    case 6: if (claimed.containsKey(other)) cost -= 32; break;
                    case 8: cost = current ? -64 : s.random.nextInt(32); break;
                }
            }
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
