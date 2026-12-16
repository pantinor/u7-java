package ultima7;

import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import ultima7.GameData.ObjectEntry;

final class CombatSystem {

    private final Map<ObjectEntry, CombatState> states = new IdentityHashMap<>();
    private final UsecodeWorld world;
    private final CombatResolver resolver;
    private final Consumer<String> trace;
    private java.util.function.IntConsumer sound = id -> {
    };
    private final ArrayList<ObjectEntry> turn = new ArrayList<>();
    private static final Comparator<ObjectEntry> TURN_ORDER = Comparator.comparingInt(o -> o.npc.id);
    private Consumer<Impact> feedback = event -> {
    };

    private static final int[][] POSES = {
        {3, 6}, {3, 4, 6}, {3, 5, 6}, {3, 4, 5, 6},
        {3, 9}, {3, 7, 9}, {3, 8, 9}, {3, 7, 8, 9}
    };

    static final class Strike {

        final ObjectEntry target;
        final ActorMotion motion;
        final int[] poses;
        final int facing, hitSound;
        int index;
        double elapsed;

        Strike(ActorMotion motion, ObjectEntry target, CombatResolver.Stats stats) {
            this.motion = motion;
            this.target = target;
            poses = POSES[stats.animation];
            hitSound = stats.hitSound;
            motion.face(ActorMotion.x(target), ActorMotion.y(target));
            facing = motion.actor.frameIndex & 48;
            motion.combatPose(facing, poses[0]);
        }
    }

    static final class Impact {

        final ObjectEntry actor, target;
        final int damage;
        final String text;

        Impact(ObjectEntry actor, ObjectEntry target, int damage, String text) {
            this.actor = actor;
            this.target = target;
            this.damage = damage;
            this.text = text;
        }
    }

    void onSound(java.util.function.IntConsumer listener) {
        sound = listener;
    }

    void onImpact(Consumer<Impact> listener) {
        feedback = listener;
    }

    CombatSystem(UsecodeWorld world, Random random, Consumer<String> trace) {
        this.world = world;
        resolver = new CombatResolver(random);
        this.trace = trace;
    }

    void enter(ObjectEntry actor) {
        if (world.hasCombatant(actor)) {
            states.computeIfAbsent(actor, key -> new CombatState());
        }
    }

    void leave(ObjectEntry actor) {
        CombatState state = states.remove(actor);
        if (state != null) {
            stop(actor, state);
        }
    }

    void clear() {
        states.forEach(this::stop);
        states.clear();
    }

    boolean attacking(ObjectEntry actor) {
        CombatState state = states.get(actor);
        return state != null && state.strike != null;
    }

    boolean pending(Strike strike) {
        CombatState state = states.get(strike.motion.actor);
        return state != null && state.strike == strike;
    }

    private void stop(ObjectEntry actor, CombatState state) {
        if (state.strike != null && world.hasCombatant(actor) && world.health(actor) > 0
                && !world.scripted(actor) && !world.asleep(actor)) {
            state.strike.motion.stand();
        }
        state.strike = null;
    }

    void update(double delta) {
        if (states.isEmpty()) {
            return;
        }
        var entries = states.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            ObjectEntry actor = entry.getKey();
            if (!world.hasCombatant(actor)) {
                entries.remove();
            } else if (world.health(actor) > 0 && !world.cannotAct(actor, false)) {
                entry.getValue().advance(delta, world.dexterity(actor));
            }
        }
    }

    boolean ready(ObjectEntry actor) {
        CombatState state = states.get(actor);
        return state != null && state.ready() && world.hasCombatant(actor)
                && world.health(actor) > 0 && !world.cannotAct(actor, false);
    }

    void animate(double delta, NpcSimulation simulation, WorldCollision map) {
        if (states.isEmpty()) {
            return;
        }
        turn.clear();
        turn.addAll(states.keySet());
        turn.sort(TURN_ORDER);
        for (ObjectEntry actor : turn) {
            CombatState state = states.get(actor);
            if (state == null) {
                continue;
            }
            ObjectEntry target = simulation.opponent(actor);
            Strike strike = state.strike;
            if (target == null || world.scripted(actor) || world.cannotAct(actor, false)
                    || !simulation.validOpponent(actor, target) || strike != null && strike.target != target) {
                stop(actor, state);
                continue;
            }
            if (strike == null) {
                if (!state.ready() || !inReach(map, actor, target)) {
                    continue;
                }
                state.spend();
                CombatResolver.Stats stats = world.combatStats(actor);
                state.strike = new Strike(new ActorMotion(map, actor), target, stats);
                simulation.caughtFleeing(state.strike);
                sound.accept(stats.attackSound);
                continue;
            }
            strike.elapsed += delta;
            while (strike.elapsed >= NpcSimulation.STEP_SECONDS && state.strike != null) {
                strike.elapsed -= NpcSimulation.STEP_SECONDS;
                if (++strike.index < strike.poses.length) {
                    strike.motion.combatPose(strike.facing, strike.poses[strike.index]);
                    continue;
                }
                stop(actor, state);
                if (!inReach(map, actor, target)) {
                    feedback.accept(new Impact(actor, target, 0, "Miss"));
                    break;
                }
                CombatResolver.Result result = roll(actor, target);
                boolean conscious = world.health(target) > 0;
                int damage = world.applyCombatDamage(actor, target, result.damage);
                if (result.hit) {
                    sound.accept(damage > 0 ? strike.hitSound : CombatSounds.BLOCK);
                }
                String text = !result.hit ? "Miss" : damage == 0 ? "Blocked" : "-" + damage;
                if (world.isDead(target)) {
                    text += "  Dead";
                } else if (conscious && world.health(target) <= 0) {
                    text += "  Unconscious";
                }
                feedback.accept(new Impact(actor, target, damage, text));
                if (simulation.pauseAfterImpact(target)) {
                    turn.clear();
                    return;
                }
            }
        }
        turn.clear();
    }

    private boolean inReach(WorldCollision map, ObjectEntry actor, ObjectEntry target) {
        return NpcPathfinder.adjacent(map, actor, target, ActorMotion.x(actor), ActorMotion.y(actor), actor.tz)
                && map.canSeeActor(actor, target, 1);
    }

    CombatResolver.Result resolve(ObjectEntry actor, ObjectEntry target) {
        if (actor == target || !ready(actor) || !world.hasCombatant(target)) {
            throw new IllegalStateException("Invalid combat action");
        }
        states.get(actor).spend();
        return roll(actor, target);
    }

    private CombatResolver.Result roll(ObjectEntry actor, ObjectEntry target) {
        CombatResolver.Result result = resolver.resolve(world.combatStats(actor), world.combatStats(target));
        if (trace != null) {
            trace.accept(UsecodeWorld.name(actor) + " vs " + UsecodeWorld.name(target) + " " + result);
        }
        return result;
    }
}
