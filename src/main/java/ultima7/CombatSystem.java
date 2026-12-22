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
    private final Random random;
    private final Consumer<String> trace;
    private java.util.function.IntConsumer sound = id -> {
    };
    private final ArrayList<ObjectEntry> turn = new ArrayList<>();
    final ArrayList<Projectile> projectiles = new ArrayList<>();
    private static final Comparator<ObjectEntry> TURN_ORDER = Comparator.comparingInt(o -> o.npc.id);
    private Consumer<Impact> feedback = event -> {
    };

    private static final int[][] POSES = {
        {3, 6}, {3, 4, 6}, {3, 5, 6}, {3, 4, 5, 6},
        {3, 9}, {3, 7, 9}, {3, 8, 9}, {3, 7, 8, 9}
    };

    private static final class CombatState {

        private static final int COST = 30;
        private int points;
        private double elapsed;
        Strike strike;
        boolean consideredAbility;

        void advance(double delta, int dexterity) {
            if (strike != null || ready()) {
                return;
            }
            elapsed += delta;
            while (elapsed >= NpcSimulation.STEP_SECONDS) {
                elapsed -= NpcSimulation.STEP_SECONDS;
                points += Math.max(0, dexterity);
                if (ready()) {
                    elapsed = 0;
                    break;
                }
            }
        }

        boolean ready() {
            return points >= COST;
        }

        void spend() {
            if (!ready()) {
                throw new IllegalStateException("Action not ready");
            }
            consideredAbility = false;
            points -= COST;
        }
    }

    static final class Strike {

        final ObjectEntry target;
        final ActorMotion motion;
        final int[] poses;
        final int facing;
        final RangedAttack shot;
        final boolean seated;
        int index;
        double elapsed;

        Strike(ActorMotion motion, ObjectEntry target, CombatResolver.Stats stats, boolean seated) {
            this.motion = motion;
            this.target = target;
            poses = POSES[stats.animation];
            shot = stats.shot;
            this.seated = seated;
            if (!seated) motion.face(ActorMotion.x(target), ActorMotion.y(target));
            facing = motion.actor.frameIndex & 48;
            if (!seated) motion.combatPose(facing, poses[0]);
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
        this.random = random;
        resolver = new CombatResolver(random);
        this.trace = trace;
    }

    void enter(ObjectEntry actor) {
        if (world.hasCombatant(actor)) {
            states.computeIfAbsent(actor, key -> new CombatState());
        }
    }

    void interrupt(ObjectEntry actor) {
        CombatState state = states.get(actor);
        if (state != null) stop(actor, state);
    }

    void leave(ObjectEntry actor) {
        CombatState state = states.remove(actor);
        if (state != null) {
            stop(actor, state);
        }
    }

    void clear() {
        projectiles.clear();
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
        if (state.strike != null && !state.strike.seated && world.hasCombatant(actor) && world.health(actor) > 0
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
            } else if (world.health(actor) > 0 && !world.cannotAct(actor, false) && !world.casting(actor)) {
                entry.getValue().advance(delta, world.dexterity(actor));
            }
        }
    }

    boolean ready(ObjectEntry actor) {
        CombatState state = states.get(actor);
        return state != null && state.ready() && world.hasCombatant(actor)
                && world.health(actor) > 0 && !world.cannotAct(actor, false);
    }

    void prepare(ObjectEntry actor, ObjectEntry target) {
        if (target == null || attacking(actor) || world.scripted(actor) || world.cannotAct(actor, false)
                || actor != world.actor(-356) && !world.isParty(actor) || world.combatAlignment(actor) != CombatAI.GOOD
                || world.combatBook(actor) != null) return;
        world.inventoryFor(actor).prepareCombat(CombatAI.distance(actor, target), world.onDeck(actor));
    }

    int approachRange(ObjectEntry actor, ObjectEntry target) {
        SpellCasting magic = world.combatBook(actor);
        if (magic != null && magic.readyForCombat() && magic.usefulAgainst(target)) return SpellCatalog.COMBAT_RANGE;
        return world.combatStats(actor, CombatAI.distance(actor, target)).reach;
    }

    boolean monsterAction(ObjectEntry actor, ObjectEntry target, WorldCollision map, boolean fleeing) {
        CombatState state = states.get(actor);
        if (state == null || state.consideredAbility || state.strike != null || !ready(actor)) return false;
        // Roll once per affordable attack, never once per rendered frame.
        state.consideredAbility = true;
        if (MonsterAbilities.act(world, map, actor, target, fleeing, random)) {
            state.spend();
            return true;
        }
        return false;
    }

    void animate(double delta, NpcSimulation simulation, WorldCollision map) {
        if (advanceShots(delta, simulation, map)) return;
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
                if (!state.ready() || waitingForReturn(actor)) continue;
                if (monsterAction(actor, target, map, false)) {
                    simulation.resetCombatPath(actor);
                    continue;
                }
                if (actor.npc.autoAid && !simulation.directed(actor)) {
                    SpellCasting aid = world.equippedBook(actor, false);
                    if (aid != null && aid.aid()) {
                        state.spend();
                        continue;
                    }
                }
                SpellCasting magic = world.combatBook(actor);
                if (magic != null) {
                    if (!magic.readyForCombat()) {
                        magic.inventory.readyFallback(magic.book);
                    } else if (magic.usefulAgainst(target)) {
                        if (magic.offensiveTarget(target) != null) continue;
                        String error = magic.autoCast(target);
                        if (error == null) state.spend();
                        else world.message(error);
                        continue;
                    }
                }
                CombatResolver.Stats stats = attackStats(map, actor, target);
                if (!inReach(map, actor, target, stats)) continue;
                state.spend();
                state.strike = new Strike(new ActorMotion(map, actor), target, stats, world.onDeck(actor));
                if (stats.shot == null) simulation.caughtFleeing(state.strike);
                sound.accept(stats.attackSound);
                continue;
            }
            strike.elapsed += delta;
            while (strike.elapsed >= NpcSimulation.STEP_SECONDS && state.strike != null) {
                strike.elapsed -= NpcSimulation.STEP_SECONDS;
                if (++strike.index < strike.poses.length) {
                    if (!strike.seated) strike.motion.combatPose(strike.facing, strike.poses[strike.index]);
                    continue;
                }
                stop(actor, state);
                CombatResolver.Stats attack = attackStats(map, actor, target);
                if (!inReach(map, actor, target, attack)
                        || (attack.shot == null ? null : attack.shot.weapon)
                        != (strike.shot == null ? null : strike.shot.weapon)) {
                    feedback.accept(new Impact(actor, target, 0, "Miss"));
                    break;
                }
                if (attack.shot != null) {
                    projectiles.add(new Projectile(map, actor, target, attack));
                    if (actor.npc.generated() && attack.shot.weapon.readySpell && !world.isParty(actor)) {
                        MonsterAbilities.readySpell(actor, world.inventoryFor(actor), random);
                    }
                    break;
                }
                impact(actor, target, attack);
                if (simulation.pauseAfterImpact(target)) {
                    turn.clear();
                    return;
                }
            }
        }
        turn.clear();
    }

    void reportDamage(ObjectEntry source, ObjectEntry target, int damage) {
        feedback.accept(new Impact(source, target, damage, "-" + damage));
    }

    void playSound(int id) {
        if (id >= 0) sound.accept(id);
    }

    int damage(int strength, int points, int type, ObjectEntry target) {
        return resolver.damage(strength, points, type,
                target.npc == null ? null : world.combatStats(target), 0, -1).damage;
    }

    boolean impact(ObjectEntry actor, ObjectEntry target, CombatResolver.Stats attack) {
        CombatResolver.Stats defense = world.combatStats(target);
        CombatResolver.Result result = roll(actor, target, attack, defense);
        boolean conscious = world.health(target) > 0;
        int damage = world.applyCombatDamage(actor.npc == null ? null : actor, target, result.damage, attack.type);
        String powers = result.hit ? resolver.applyPowers(world, actor, target, attack, defense, damage) : "";
        if (result.hit) {
            world.weaponHit(actor, target, attack.usecode);
            sound.accept(damage > 0 || !powers.isEmpty() ? attack.hitSound : CombatSounds.BLOCK);
        }
        String text = !result.hit ? "Miss" : damage > 0 ? "-" + damage : powers.isEmpty() ? "Blocked" : powers;
        if (damage > 0 && !powers.isEmpty()) text += "  " + powers;
        if (world.isDead(target)) {
            text += "  Dead";
        } else if (conscious && world.health(target) <= 0) {
            text += "  Unconscious";
        }
        feedback.accept(new Impact(actor, target, damage, text));
        return result.hit;
    }

    private boolean waitingForReturn(ObjectEntry actor) {
        for (Projectile p : projectiles) {
            if (p.actor == actor && p.shot.returning) return true;
        }
        return false;
    }

    private boolean advanceShots(double delta, NpcSimulation simulation, WorldCollision map) {
        for (int i = projectiles.size() - 1; i >= 0; i--) {
            Projectile p = projectiles.get(i);
            if (!p.advance(delta, map)) continue;
            projectiles.remove(i);
            if (p.returning) continue;
            boolean hit = false, paused = false;
            if (p.shot.explosive) {
                paused = simulation.scriptedCombat.explode(p.actor, p.attack,
                        Math.round(p.x), Math.round(p.y), p.ground);
            } else if (p.target != null && p.target.npc == null && p.target.currentChunk != null) {
                if (!p.blocked && p.near(map, p.target, 1)) {
                    simulation.scriptedCombat.hitObject(p.actor, p.target, p.attack);
                }
            } else if (world.canTakeCombatDamage(p.target)) {
                if (!p.blocked && p.near(map, p.target, 2)) {
                    hit = impact(p.actor, p.target, p.attack);
                    paused = simulation.pauseAfterImpact(p.target);
                } else {
                    feedback.accept(new Impact(p.actor, p.target, 0, p.blocked ? "Blocked" : "Miss"));
                }
            }
            p.shot.land(p.item, map, Math.round(p.x), Math.round(p.y), p.ground, hit);
            if (p.shot.returning && world.hasCombatant(p.actor)) projectiles.add(new Projectile(map, p));
            if (paused) return true;
        }
        return false;
    }

    private CombatResolver.Stats attackStats(WorldCollision map, ObjectEntry actor, ObjectEntry target) {
        int distance = NpcPathfinder.adjacent(map, actor, target, ActorMotion.x(actor), ActorMotion.y(actor), actor.tz)
                ? 1 : CombatAI.distance(actor, target);
        return world.combatStats(actor, distance);
    }

    boolean inReach(WorldCollision map, ObjectEntry actor, ObjectEntry target) {
        SpellCasting magic = world.combatBook(actor);
        if (magic != null && magic.usefulAgainst(target) && magic.readyForCombat()) {
            return magic.offensiveTarget(target) == null;
        }
        return inReach(map, actor, target, attackStats(map, actor, target));
    }

    private boolean inReach(WorldCollision map, ObjectEntry actor, ObjectEntry target, CombatResolver.Stats attack) {
        if (attack.shot != null && attack.shot.unblockable) return CombatAI.distance(actor, target) <= attack.reach;
        return (attack.shot != null || Math.abs(actor.tz - target.tz) <= 1)
                && map.canSeeActor(actor, target, attack.reach);
    }

    CombatResolver.Result resolve(ObjectEntry actor, ObjectEntry target) {
        if (actor == target || !ready(actor) || !world.hasCombatant(target)) {
            throw new IllegalStateException("Invalid combat action");
        }
        states.get(actor).spend();
        return roll(actor, target, world.combatStats(actor), world.combatStats(target));
    }

    private CombatResolver.Result roll(ObjectEntry actor, ObjectEntry target,
            CombatResolver.Stats attack, CombatResolver.Stats defense) {
        CombatResolver.Result result = resolver.resolve(attack, defense);
        if (trace != null) {
            trace.accept(UsecodeWorld.name(actor) + " vs " + UsecodeWorld.name(target) + " " + result);
        }
        return result;
    }
}
