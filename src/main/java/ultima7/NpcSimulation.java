package ultima7;

import com.badlogic.gdx.scenes.scene2d.Action;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.function.BooleanSupplier;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class NpcSimulation extends Action implements AutoCloseable {

    static final int EVENT_BUDGET = 64, PATH_BUDGET = 256, PATH_SLICE = 32;
    private static final int RESULT_BUDGET = 16;
    static final int ACTIVE_RADIUS = 40, INACTIVE_RADIUS = 48;
    static final double STEP_SECONDS = .2, GAME_MINUTE_SECONDS = 5;
    private static final double FLEE_STEP_SECONDS = 2 * STEP_SECONDS;
    static final int COMBAT = 0, DANCE = 4, STAND = 10, LOITER = 11, SLEEP = 14, WAIT = 15, FOLLOW = 31;

    private static final int[][] FORMATION = {
        {-2, 2}, {2, 2},
        {-4, 4}, {0, 4}, {4, 4},
        {-2, 6}, {2, 6}, {-6, 6}, {6, 6}
    };

    static final class State {

        final ObjectEntry actor;
        final ActorMotion motion;
        final Random random;
        int type, ax, ay, az, gx, gy, gz, tolerance, pathIndex, retries, phase, patrol, patrolDirection = 1;
        int followX, followY, followZ;
        boolean active, travel, walking, talked;
        double due;
        NpcSchedules.Entry daily;
        NpcPathfinder search;
        NpcTaskExecutor.Request pending;
        List<NpcPathfinder.PathStep> path;
        ObjectEntry furniture, station;
        ObjectEntry opponent, unreachable;
        CombatControls.Order order;
        double retryAt, repositionAt;
        boolean fleeing;
        CombatSystem.Strike incoming;
        int floorX, floorY, floorZ;
        boolean lying;

        State(WorldCollision world, ObjectEntry actor) {
            this.actor = actor;
            motion = new ActorMotion(world, actor);
            random = new Random(0x7531L + actor.npc.id);
            type = actor.npc.schedule;
            ax = ActorMotion.x(actor);
            ay = ActorMotion.y(actor);
            az = actor.tz;
        }
    }

    private final WorldCollision world;
    private final NpcTaskExecutor planner;
    private final Map<Integer, State> outstanding = new HashMap<>();
    private final List<NpcTaskExecutor.Result> completed = new ArrayList<>(RESULT_BUDGET);
    private final NpcSchedules schedules;
    private final UsecodeWorld usecode;
    private final ObjectEntry avatar;
    private final List<ObjectEntry> roster;
    private final DoorInteraction doors;
    private final List<State> states = new ArrayList<>();
    private final List<State> partyFollowers = new ArrayList<>();
    private final Map<ObjectEntry, State> byActor = new IdentityHashMap<>();
    private final Map<ObjectEntry, State> furnitureUsers = new IdentityHashMap<>();
    private final PriorityQueue<State> events = new PriorityQueue<>(Comparator.comparingDouble((State s) -> s.due).thenComparingInt(s -> s.actor.npc.id));
    private State justDismissed;
    private BooleanSupplier paused = () -> false;
    final CombatSystem combat;
    final ScriptedCombat scriptedCombat;
    CombatControls controls;
    private final CombatAI combatAI;
    private boolean avatarThreatened;
    private double seconds, activationAt;
    private int initialMinutes = 360, previousPeriod = 2, pathCursor;
    int lastEvents, lastPathNodes;

    private State rest;
    static final int SIT = 16;
    private static final int[] SEAT_DX = {0, 1, 0, -1}, SEAT_DY = {-1, 0, 1, 0};
    private int callback, callbackEvent, failureFunction, failureEvent;
    private ObjectEntry failureTarget, seatedAt;
    private float darkness;
    private boolean fadingOut;
    private final Map<ObjectEntry, Double> wakeTimes = new IdentityHashMap<>();
    private final Random recovery = new Random();

    boolean resting() {
        return rest != null;
    }

    void fade(boolean out) {
        if (rest != null) {
            fadingOut = out;
        }
    }

    float darkness() {
        return darkness;
    }

    void advanceTime(int ticks) {
        // Usecode supplies 25 ticks per minute. Keep real-time script deadlines intact.
        // The bed script already deducts food for skipped hours.
        initialMinutes += (Math.max(0, ticks) / 25 + 7) / 15 * 15;
        usecode.weather.update(gameMinutes(), avatar);
    }

    void timedSleep(ObjectEntry actor, boolean asleep) {
        if (usecode.health(actor) <= 0) {
            return;
        }
        ActorMotion motion = new ActorMotion(world, actor);
        if (!asleep) {
            wakeTimes.remove(actor);
            if (actor == avatar && rest != null && rest.lying) {
                finishRest();
            } else if (scheduleType(actor) == SLEEP && !usecode.isDead(actor)) {
                setSchedule(actor, STAND);
            } else if ((actor.frameIndex & 15) == 13 && !usecode.isDead(actor)) {
                motion.stand();
            }
        } else if (scheduleType(actor) != SLEEP && !usecode.isDead(actor)) {
            State s = byActor.get(actor);
            if (s != null && s.walking) {
                cancel(s);
                if (s.active) {
                    enqueue(s, 1);
                }
            }
            wakeTimes.put(actor, seconds + 5 + Math.random() * 5);
            motion.frame((actor.frameIndex & 48) + 13);
        }
    }

    double wakeAt(ObjectEntry actor) {
        return wakeTimes.getOrDefault(actor, 0.0);
    }

    void restoreWake(ObjectEntry actor, double at) {
        if (at > 0) {
            wakeTimes.put(actor, at);
        } // Older saves can contain a fountain sleep flag without a timer.
        else if (actor == avatar && usecode.asleep(actor)) {
            timedSleep(actor, true);
        }
    }

    private void updateSleep(float delta) {
        darkness = Math.max(0, Math.min(1, darkness + (fadingOut ? 1 : -1) * delta * 2));
        if (!wakeTimes.isEmpty()) {
            wakeSleepers();
        }
        if (rest != null && seconds >= rest.due) {
            updateRest(rest);
        }
    }

    private void wakeSleepers() {
        var it = wakeTimes.entrySet().iterator();
        while (it.hasNext()) {
            var timer = it.next();
            ObjectEntry actor = timer.getKey();
            if (usecode.isDead(actor)) {
                it.remove();
                continue;
            }
            if (seconds < timer.getValue()) {
                continue;
            }
            if (usecode.health(actor) <= 0) {

                timer.setValue(seconds + GAME_MINUTE_SECONDS / 2);
                if (recovery.nextInt(6) == 0) {
                    usecode.recoverConsciousness(actor);
                }
                if (usecode.health(actor) <= 0) {
                    continue;
                }
            }
            it.remove();
            if (scheduleType(actor) != SLEEP) {
                usecode.sleeping(actor, false);
                new ActorMotion(world, actor).stand();
            }
        }
    }

    private void updateRest(State s) {
        if (s.lying) {
            // Fail safe if a modded script never sends its wake callback.
            finishRest();
            return;
        }
        ObjectEntry target = s.furniture;
        if (target.currentChunk == null || usecode.cannotAct(avatar, false)) {
            finishRest();
            return;
        }
        if (!s.search.done) {
            lastPathNodes += s.search.advance(PATH_SLICE);
        }
        if (!s.search.done) {
            return;
        }
        List<NpcPathfinder.PathStep> path = s.search.path;
        if (path != null && s.pathIndex < path.size()) {
            NpcPathfinder.PathStep step = path.get(s.pathIndex++);
            if (s.motion.step(step.x, step.y, step.z)) {
                s.due = seconds + STEP_SECONDS;
                return;
            }
            // Passengers can cross the Avatar's path while everyone boards at once.
            if (s.type == SIT && usecode.barges != null && usecode.barges.under(target) != null && s.retries++ < 4) {
                s.search = new NpcPathfinder(world, s.motion, seatX(target), seatY(target), target.tz, 0);
                s.pathIndex = 0;
                s.due = seconds + STEP_SECONDS;
                return;
            }
        } else if (path != null && (callback != 0 || world.canReach(avatar, target))) {
            if (s.type == SIT) {
                finishRest();
                if (ActorMotion.x(avatar) == seatX(target) && ActorMotion.y(avatar) == seatY(target)
                        && avatar.tz == target.tz && !occupiedFurniture(target, s, false)) {
                    if (s.motion.frame(seatFrame(target))) {
                        seatedAt = target;
                    }
                }
                if (seatedAt == null) {
                    leaveSeat();
                }
                return;
            }
            if (callback != 0) {
                finishRest();
                usecode.queue(target, callback, callbackEvent);
                return;
            }
            if (!occupiedFurniture(target, s, true) && lieDown(s)) {
                s.due = seconds + 8;
                usecode.queue(target, 0x622, Usecode.DOUBLE_CLICK);
                return;
            }
        }
        finishRest();
        if (s.type == SIT) {
            leaveSeat();
        }
        if (failureTarget != null) {
            usecode.queue(failureTarget, failureFunction, failureEvent);
        } else {
            usecode.message("I cannot reach that spot.");
        }
    }

    boolean approachObject(ObjectEntry target, int x, int y, int z, int function, int event) {
        if (rest != null || target == null || target.currentChunk == null || usecode.cannotAct(avatar, false)) {
            return false;
        }
        State s = new State(world, avatar);
        if (function == 0) {
            target = bedTop(target);
        }
        if (furnitureUsers.containsKey(target) || function == 0 && occupiedFurniture(target, s, true)) {
            usecode.message("That bed is occupied.");
            return false;
        }
        s.search = function == 0 ? new NpcPathfinder(world, s.motion, target)
                : new NpcPathfinder(world, s.motion, x, y, z, 0);
        if (function != 0) {
            if (s.motion.footprintLift(x, y, z, avatar.frameIndex & 48, null) != z) {
                return false;
            }
            // The bedroll script tries adjacent destinations until one succeeds.
            while (!s.search.done) {
                s.search.advance(PATH_SLICE);
            }
            if (s.search.path == null) {
                return false;
            }
        }
        s.type = function == 0 ? SLEEP : FOLLOW;
        s.furniture = target;
        furnitureUsers.put(target, s);
        failureTarget = null;
        callback = function;
        callbackEvent = event;
        rest = s;
        return true;
    }

    void pathFailure(int function, ObjectEntry target, int event) {
        if (rest != null && callback != 0) {
            failureTarget = target;
            failureFunction = function;
            failureEvent = event;
        }
    }

    private static int seatX(ObjectEntry chair) {
        return ActorMotion.x(chair) + SEAT_DX[chair.frameIndex & 3];
    }

    private static int seatY(ObjectEntry chair) {
        return ActorMotion.y(chair) + SEAT_DY[chair.frameIndex & 3];
    }

    private static int seatFrame(ObjectEntry chair) {
        int dir = chair.frameIndex & 3;
        return PlayerMovement.standingFrame(ActorMotion.direction(SEAT_DX[dir], SEAT_DY[dir])) + 10;
    }

    private List<ObjectEntry> availableCarpetChairs(List<ObjectEntry> party) {
        if (usecode.barges == null) {
            return List.of();
        }
        List<ObjectEntry> chairs = new ArrayList<>();
        for (ObjectEntry chair : usecode.barges.carpetChairs()) {
            State user = furnitureUsers.get(chair);
            if (user != null && !party.contains(user.actor)) {
                continue;
            }
            int x = seatX(chair), y = seatY(chair);
            if (world.chunkAt(x / 16, y / 16) == null) {
                continue;
            }
            boolean occupied = roster.stream().anyMatch(o -> o.currentChunk != null && !o.hidden
                    && ActorMotion.x(o) == x && ActorMotion.y(o) == y && o.tz / 5 == chair.tz / 5 && !party.contains(o));
            if (!occupied) {
                chairs.add(chair);
            }
        }
        chairs.sort(Comparator.comparingInt(NpcSimulation::seatY).thenComparingInt(NpcSimulation::seatX));
        return chairs;
    }

    int[] carpetDestination() {
        List<ObjectEntry> chairs = availableCarpetChairs(usecode.partyMembers());
        if (chairs.isEmpty()) {
            return null;
        }
        ObjectEntry first = chairs.get(0);
        return new int[]{seatX(first), seatY(first), first.tz};
    }

    boolean teleportToCarpet() {
        List<ObjectEntry> party = usecode.partyMembers();
        List<ObjectEntry> chairs = availableCarpetChairs(party);
        if (chairs.size() < party.size() || party.isEmpty()) {
            return false;
        }
        if (controls != null) {
            controls.reset();
        }
        beforeRelocation(avatar, seatX(chairs.get(0)), seatY(chairs.get(0)), chairs.get(0).tz);
        combat.leave(avatar);
        avatarThreatened = false;
        for (int i = 0; i < party.size(); i++) {
            ObjectEntry member = party.get(i), chair = chairs.get(i);
            ActorMotion motion = new ActorMotion(world, member);
            if (member == avatar) {
                seatedAt = chair;
            } else {
                setSchedule(member, SIT);
                State state = byActor.get(member);
                state.furniture = chair;
                furnitureUsers.put(chair, state);
            }
            motion.move(seatX(chair), seatY(chair), chair.tz);
            motion.frame(seatFrame(chair));
        }
        activationAt = 0;
        usecode.barges.arriveAtCarpet(seatedAt);
        return true;
    }

    void sitDown(ObjectEntry actor, ObjectEntry chair) {
        if (actor == null || actor.npc == null || actor.currentChunk == null || chair == null
                || chair.currentChunk == null || usecode.cannotAct(actor, false)) {
            return;
        }
        State s = actor == avatar ? new State(world, avatar) : byActor.get(actor);
        // A passenger may still be standing on the script's assigned seat while
        // the party boards. Reserve a free seat on this vessel instead.
        if (s != null && usecode.barges != null && (actor == avatar || usecode.isParty(actor))
                && (furnitureUsers.containsKey(chair) || occupiedFurniture(chair, s, false))) {
            ObjectEntry ship = usecode.barges.under(chair);
            ObjectEntry current = usecode.barges.under(actor);
            if (ship != null && (current == null || ship == current)) {
                for (ObjectEntry other : nearby(ActorMotion.x(ship), ActorMotion.y(ship), Math.max(ship.bargeWidth, ship.bargeHeight))) {
                    if (other.shapeIndex == 292 && usecode.barges.under(other) == ship
                            && !furnitureUsers.containsKey(other) && !occupiedFurniture(other, s, false)) {
                        chair = other;
                        break;
                    }
                }
            }
        }
        if (s == null || furnitureUsers.containsKey(chair) || occupiedFurniture(chair, s, false)) {
            if (actor == avatar) {
                usecode.message("That chair is occupied.");
            }
            return;
        }
        if (actor == avatar) {
            if (rest != null) {
                return;
            }
            if (controls != null) {
                controls.cancel(actor);
            }
            s.type = SIT;
            s.search = new NpcPathfinder(world, s.motion, seatX(chair), seatY(chair), chair.tz, 0);
            rest = s;
            callback = 0;
            failureTarget = null;
        } else {
            setSchedule(actor, SIT);
        }
        if (actor == avatar && usecode.barges != null) {
            usecode.barges.board(chair);
        }
        s.furniture = chair;
        furnitureUsers.put(chair, s);
    }

    private void leaveSeat() {
        seatedAt = null;
        for (State follower : partyFollowers) {
            if (follower.type == SIT) {
                setSchedule(follower.actor, FOLLOW);
            }
        }
    }

    private void releaseStrandedPassengers() {
        if (usecode.barges == null || scheduleType(avatar) == SIT || usecode.barges.driving()) {
            return;
        }
        for (State follower : partyFollowers) {
            if (follower.type == SIT && usecode.barges.under(follower.furniture) != null) {
                setSchedule(follower.actor, FOLLOW);
            }
        }
    }

    void beforeRelocation(ObjectEntry actor, int x, int y, int lift) {
        combat.interrupt(actor);
        if (controls != null) {
            controls.cancel(actor);
        }
        if (actor == avatar) {
            finishRest();
            if (seatedAt != null) {
                leaveSeat();
            }
        } else {
            State s = byActor.get(actor);
            if (s != null) {
                int type = s.type;
                if (type == SIT) {
                    type = usecode.isParty(actor) ? FOLLOW : WAIT;
                }
                setSchedule(actor, type);
                s.ax = x;
                s.ay = y;
                s.az = lift;
            }
        }
    }

    private void finishRest() {
        if (rest == null) {
            return;
        }
        State s = rest;
        rest = null;
        fadingOut = false;
        releaseFurniture(s);
        if (!usecode.cannotAct(avatar, false)) {
            s.motion.stand();
        }
    }

    NpcSimulation(WorldCollision world, NpcSchedules schedules, UsecodeWorld usecode) {
        this.world = world;
        planner = new NpcTaskExecutor(new NavigationMap(world));
        this.schedules = schedules;
        this.usecode = usecode;
        combat = new CombatSystem(usecode, new Random(), null);
        scriptedCombat = new ScriptedCombat(this, usecode, world);
        avatar = usecode.actor(-356);
        combatAI = new CombatAI(usecode, world, avatar);
        roster = usecode.actors();
        doors = new DoorInteraction(world, null);
        for (ObjectEntry actor : roster) {
            if (actor == avatar || actor.currentChunk == null || actor.npc.dead) {
                continue;
            }
            State s = new State(world, actor);
            states.add(s);
            byActor.put(actor, s);
            if (usecode.isParty(actor)) {
                partyFollowers.add(s);
            }
            s.daily = schedules.at(actor.npc.id, previousPeriod);
            if (!usecode.isParty(actor) && s.type != WAIT && s.type != COMBAT && s.daily != null) {
                applyDaily(s);
            }
        }

        if (avatar != null && avatar.currentChunk != null && (avatar.frameIndex & 15) == 10) {
            int x = ActorMotion.x(avatar), y = ActorMotion.y(avatar);
            for (ObjectEntry chair : nearby(x, y, 1)) {
                if ((chair.shapeIndex == 292 || chair.shapeIndex == 873) && chair.tz == avatar.tz
                        && seatX(chair) == x && seatY(chair) == y && avatar.frameIndex == seatFrame(chair)) {
                    seatedAt = chair;
                    break;
                }
            }
        }
        usecode.bindSimulation(this);
        world.bindSimulation(this);
    }

    @Override
    public void close() {
        planner.close();
        outstanding.clear();
        completed.clear();
    }

    private boolean canYield(ObjectEntry mover, State blocker) {
        if (blocker == null || mover == null || usecode.scripted(mover) || usecode.cannotAct(mover, false)) {
            return false;
        }
        ObjectEntry other = blocker.actor;
        boolean companion = usecode.isParty(other);
        boolean retreat = companion && controls != null && controls.retreating();
        if (other.hidden || usecode.cannotAct(other, false) || usecode.scripted(other)
                || blocker.lying || blocker.furniture != null || blocker.type == SLEEP
                || (other.frameIndex & 15) >= 10 && (other.frameIndex & 15) <= 13
                || !retreat && (blocker.opponent != null || blocker.type == COMBAT || combat.attacking(other))
                || blocker.order != null || controls != null && controls.order(other) != null) {
            return false;
        }
        if (!companion) {
            return mover == avatar && !blocker.walking && !other.npc.generated()
                    && !CombatAI.enemies(CombatAI.GOOD, usecode.combatAlignment(other));
        }
        if (mover == avatar) {
            return true;
        }
        int priority = partyFollowers.indexOf(byActor.get(mover));
        return priority >= 0 && priority < partyFollowers.indexOf(blocker);
    }

    boolean makeRoom(ObjectEntry mover, ObjectEntry other, int fromX, int fromY, int lift, boolean commit) {
        State blocker = byActor.get(other);
        if (!canYield(mover, blocker)) {
            return false;
        }
        ShapeRecord a = world.record(mover.shapeIndex), b = world.record(other.shapeIndex);
        if (a.dims[0] != 1 || a.dims[1] != 1 || b.dims[0] != 1 || b.dims[1] != 1) {
            return false;
        }
        int x = ActorMotion.x(other), y = ActorMotion.y(other);
        ActorMotion motion = new ActorMotion(world, mover);
        if (motion.walkingLift(fromX, fromY, lift, x, y, other) != lift) {
            return false;
        }
        if (commit && (ActorMotion.x(mover) != fromX || ActorMotion.y(mover) != fromY || mover.tz != lift)) {
            return false;
        }

        int dx = x - fromX, dy = y - fromY;
        for (int i = 0; i < 6; i++) {
            int sx = i == 0 ? -dy : i == 1 ? dy : (i & 1) == 0 ? 1 : -1;
            int sy = i == 0 ? dx : i == 1 ? -dx : i < 4 ? -1 : 1;
            int tx = x + sx, ty = y + sy;
            if (tx == fromX && ty == fromY) {
                continue;
            }
            if (blocker.motion.walkingLift(x, y, lift, tx, ty, null) != lift) {
                continue;
            }
            return !commit || yieldTile(blocker, tx, ty, lift);
        }
        if (!commit && a.get3dHeight() == b.get3dHeight()) {
            return true;
        }
        if (blocker.motion.walkingLift(x, y, lift, fromX, fromY, mover) != lift) {
            return false;
        }
        return !commit || yieldTile(blocker, fromX, fromY, lift);
    }

    private boolean yieldTile(State s, int x, int y, int lift) {
        s.motion.face(x, y);
        if (!s.motion.move(x, y, lift)) {
            return false;
        }
        // The follower's old path starts at the tile it just vacated.
        s.pending = null;
        s.search = null;
        s.path = null;
        s.walking = false;
        s.retries = 0;
        if (s.active) {
            enqueue(s, STEP_SECONDS);
        }
        return true;
    }

    void pauseWhen(BooleanSupplier predicate) {
        paused = predicate;
    }

    boolean validOpponent(ObjectEntry actor, ObjectEntry target) {
        return combatAI.valid(actor, target);
    }

    ObjectEntry avatarFlankPartner(ObjectEntry target) {
        return combatAI.flankPartner(avatar, target);
    }

    boolean directed(ObjectEntry actor) {
        return controls != null && controls.order(actor) != null;
    }

    ObjectEntry opponent(ObjectEntry actor) {
        if (actor == avatar) {
            return controls == null ? null : controls.engagedOpponent();
        }
        State s = byActor.get(actor);
        return s == null || !s.active || s.order == null && (s.fleeing || combatAI.fleeing(actor)) ? null : s.opponent;
    }

    void interruptCombat(ObjectEntry actor, boolean changedSides) {
        combat.interrupt(actor);
        if (changedSides && controls != null) {
            controls.dropOrdersFor(actor);
        }
        State s = byActor.get(actor);
        if (s != null && (s.opponent != null || s.walking)) {
            changeOpponent(s, null);
        }
        activationAt = 0;
    }

    boolean moveToBody(ObjectEntry actor, ObjectEntry body) {
        ActorMotion motion = new ActorMotion(world, actor);
        if (!motion.move(ActorMotion.x(body), ActorMotion.y(body), body.tz)) {
            return false;
        }
        wakeTimes.remove(actor);
        motion.stand();
        return true;
    }

    void knockDown(ObjectEntry actor) {
        combat.leave(actor);
        if (controls != null && !usecode.canTakeCombatDamage(actor)) {
            controls.dropOrdersFor(actor);
        } else if (controls != null && controls.engagedOpponent() == actor) {
            controls.cancel(avatar);
        }
        for (State s : states) {
            if (s.actor == actor || s.opponent == actor) {
                changeOpponent(s, null);
            }
        }
        new ActorMotion(world, actor).combatPose(actor.frameIndex & 48, 13);
        if (usecode.isDead(actor)) {
            wakeTimes.remove(actor);
            partyFollowers.remove(byActor.get(actor));
        } else {
            wakeTimes.put(actor, seconds + GAME_MINUTE_SECONDS / 2);
        }
        activationAt = 0;
    }

    boolean pauseAfterImpact(ObjectEntry target) {
        if (controls == null) {
            return false;
        }
        if (controls.ally(target)) {
            controls.checkHealth(target);
        }
        return controls.paused() || usecode.isDead(avatar);
    }

    void releaseOrders() {
        for (State s : partyFollowers) {
            if (s.order != null || s.opponent != null) {
                changeOpponent(s, null);
            }
        }
        activationAt = 0;
    }

    void checkPartyHealth() {
        controls.checkHealth(avatar);
        for (State follower : partyFollowers) {
            controls.checkHealth(follower.actor);
        }
    }

    private void applyOrders() {
        controls.update();
        if (controls.engagedOpponent() != null) {
            combat.enter(avatar);
        } else if (!avatarThreatened) {
            combat.leave(avatar);
        }
        for (State s : partyFollowers) {
            CombatControls.Order order = controls.order(s.actor);
            if (s.order == order || !s.active || usecode.scripted(s.actor)) {
                continue;
            }
            changeOpponent(s, order == null ? null : order.target);
            s.order = order;
            if (order != null) {
                combat.prepare(s.actor, order.target);
            }
        }
    }

    void registerCreature(ObjectEntry actor) {
        State state = new State(world, actor);
        roster.add(actor);
        byActor.put(actor, state);
        states.add(state);
        activationAt = 0;
    }

    void unregisterCreature(ObjectEntry actor) {
        combat.leave(actor);
        for (State other : states) {
            if (other.opponent == actor) {
                changeOpponent(other, null);
            }
            if (other.unreachable == actor) {
                other.unreachable = null;
            }
        }
        activationAt = 0;
        wakeTimes.remove(actor);
        State state = byActor.remove(actor);
        if (state == null) {
            return;
        }
        cancel(state);
        states.remove(state);
        partyFollowers.remove(state);
        roster.removeIf(o -> o == actor);
        if (pathCursor >= states.size()) {
            pathCursor = 0;
        }
        if (justDismissed == state) {
            justDismissed = null;
        }
    }

    double elapsedSeconds() {
        return seconds;
    }

    int gameMinutes() {
        return initialMinutes + (int) (seconds / GAME_MINUTE_SECONDS);
    }

    int scheduleType(ObjectEntry actor) {
        if (actor == avatar) {
            if (seatedAt != null || rest != null && rest.type == SIT) {
                return SIT;
            }
            return rest != null && rest.lying ? SLEEP : FOLLOW;
        }
        State s = byActor.get(actor);
        return s == null ? actor.npc.schedule : s.opponent != null ? COMBAT : s.type;
    }

    State state(ObjectEntry actor) {
        return byActor.get(actor);
    }

    @Override
    public boolean act(float delta) {
        lastEvents = lastPathNodes = 0;
        if (paused.getAsBoolean() || !Float.isFinite(delta) || delta < 0) {
            return false;
        }
        if (usecode.recovering) {
            // Only run the death script and its delayed callbacks while the Avatar is down.
            seconds += Math.min(delta, .25f);
            usecode.updateScripts(seconds, gameMinutes() / 60 % 24);
            return false;
        }
        if (avatar != null && usecode.isDead(avatar)) {
            return false;
        }
        if (controls != null) {
            if (controls.active) {
                checkPartyHealth();
            }
            if (controls.paused()) {
                return false;
            }
            applyOrders();
        }
        justDismissed = null;

        int oldHour = gameMinutes() / 60;
        double elapsed = Math.min(delta, .25f);
        if (usecode.stoppedSeconds > 0) {
            // Keep party input and spell callbacks live without advancing NPC deadlines or the clock.
            usecode.stoppedSeconds = Math.max(0, usecode.stoppedSeconds - elapsed);
            usecode.scriptOffset += elapsed;
            usecode.updateScripts(seconds, oldHour % 24);
            return false;
        }
        seconds += elapsed;
        usecode.effects.update(elapsed);
        scriptedCombat.updateFields(elapsed, avatar);
        if (avatar != null && usecode.isDead(avatar)) {
            return false;
        }
        combat.update(elapsed);
        if (gameMinutes() / 60 != oldHour) {
            usecode.recoverHourly();
            usecode.useFood();
        }
        if (seatedAt != null && (seatedAt.currentChunk == null || avatar.frameIndex != seatFrame(seatedAt)
                || ActorMotion.x(avatar) != seatX(seatedAt) || ActorMotion.y(avatar) != seatY(seatedAt))) {
            if ((avatar.frameIndex & 15) == 10) {
                new ActorMotion(world, avatar).stand();
            }
            leaveSeat();
        }
        updateSleep(Math.min(delta, .25f));
        int period = gameMinutes() / 180;
        if (period != previousPeriod) {
            previousPeriod = period;
            for (State s : states) {
                NpcSchedules.Entry next = schedules.at(s.actor.npc.id, period % 8);
                if (!usecode.isParty(s.actor) && !usecode.isDead(s.actor) && s.type != WAIT && s.type != COMBAT
                        && next != null && (next != s.daily || next.period == period % 8)) {
                    s.daily = next;
                    cancel(s);
                    applyDaily(s);
                    if (s.active) {
                        enqueue(s, s.random.nextDouble() * 5);
                    }
                }
            }
        }
        if (seconds >= activationAt) {
            updateActivation();
            if (avatar != null) {
                scanOpponents();
            }
            activationAt = seconds + .5;
            if (controls != null && controls.paused()) {
                return false;
            }
        }
        processCompletedPaths();
        while (lastEvents < EVENT_BUDGET && !events.isEmpty() && events.peek().due <= seconds) {
            State s = events.poll();
            lastEvents++;
            if (!s.active || s.actor.currentChunk == null || usecode.isDead(s.actor)) {
                continue;
            }
            update(s);
        }

        for (int n = 0; n < states.size() && lastPathNodes < PATH_BUDGET; n++) {
            State s = states.get(pathCursor);
            pathCursor = (pathCursor + 1) % states.size();
            if (s.search == null || !s.active) {
                continue;
            }
            lastPathNodes += s.search.advance(Math.min(PATH_SLICE, PATH_BUDGET - lastPathNodes));
            if (s.search.done) {
                if (s.search.fromOffscreen) {
                    if (s.travel && !usecode.isParty(s.actor)) {
                        var path = s.search.path;
                        s.search = null;
                        finishApproach(s, path);
                    } else {
                        finishCatchUp(s);
                    }
                    continue;
                }
                s.path = s.search.path;
                s.pathIndex = 0;
                s.search = null;
                if (s.path == null) {
                    s.retries++;
                    s.motion.stand();
                }
                double retryDelay = s.opponent != null || partyFollowing(s) ? STEP_SECONDS : 1 + s.random.nextDouble();
                enqueue(s, s.path == null ? retryDelay : 0);
            }
        }
        combat.animate(elapsed, this, world);
        if (!paused.getAsBoolean()) {
            usecode.updateScripts(seconds, gameMinutes() / 60 % 24);
            releaseStrandedPassengers();
        }
        return false; // Remain installed as a single persistent Scene2D action.
    }

    void setGameMinutes(int minutes) {
        combat.clear();
        initialMinutes = Math.max(0, minutes);
        seconds = 0;
        previousPeriod = -1;
        activationAt = 0;
        events.clear();
        for (State s : states) {
            cancel(s);
            s.active = false;
        }
    }

    void setSchedule(ObjectEntry actor, int type) {
        State s = byActor.get(actor);
        if (s == null || type < 0 || type > 31) {
            return;
        }

        if (s == justDismissed) {
            justDismissed = null;
            if (type == LOITER && s.daily != null) {
                return;
            }
        }
        cancel(s);
        s.talked = false;
        s.type = type;
        s.travel = false;
        s.ax = ActorMotion.x(actor);
        s.ay = ActorMotion.y(actor);
        s.az = actor.tz;
        wakeForSchedule(s);
        activationAt = 0;
        if (s.active) {
            enqueue(s, 0);
        }
    }

    void partyChanged(ObjectEntry actor, boolean joined) {
        State s = byActor.get(actor);
        if (s == null) {
            return;
        }
        if (joined) {
            if (!partyFollowers.contains(s)) {
                partyFollowers.add(s);
            }
            setSchedule(actor, FOLLOW);
        } else {
            partyFollowers.remove(s);
            justDismissed = s;
            cancel(s);
            s.daily = schedules.at(actor.npc.id, gameMinutes() / 180 % 8);
            if (s.daily != null) {
                applyDaily(s);
            } else {
                s.type = LOITER;
                s.travel = false;
            }
            activationAt = 0;
            if (s.active) {
                enqueue(s, 0);
            }
        }
    }

    void sendHome(ObjectEntry actor) {
        if (controls != null) {
            controls.dropOrdersFor(actor);
        }
        combat.leave(actor);
        State s = byActor.get(actor);
        if (s == null) {
            return;
        }
        justDismissed = null;
        if (s.daily == null) {
            s.type = actor.npc.schedule == FOLLOW ? LOITER : actor.npc.schedule;
            s.ax = actor.npc.x;
            s.ay = actor.npc.y;
            s.az = actor.npc.lift;
            s.talked = false;
            wakeForSchedule(s);
        }
        s.travel = !placeNear(s, s.ax, s.ay, s.az, 0, 8);
        if (!s.travel && !usecode.cannotAct(actor, false)) {
            s.motion.stand();
        }
    }

    private void applyDaily(State s) {
        s.talked = false;
        s.type = s.daily.type;
        s.ax = s.daily.x;
        s.ay = s.daily.y;
        s.az = s.daily.lift;
        s.travel = distance(s.actor, s.ax, s.ay) > 3 || Math.abs(s.actor.tz - s.az) > 1;
        wakeForSchedule(s);
    }

    private void wakeForSchedule(State s) {
        if (s.type == SLEEP || wakeAt(s.actor) > 0) {
            return;
        }
        if ((s.actor.frameIndex & 15) == 13) {
            s.motion.stand();
        }
        usecode.sleeping(s.actor, false);
    }

    private void updateActivation() {
        if (avatar == null) {
            return;
        }
        int x = ActorMotion.x(avatar), y = ActorMotion.y(avatar);
        for (State s : states) {
            boolean exists = s.actor.currentChunk != null && !s.actor.hidden && !usecode.isDead(s.actor);
            int distance = distance(s.actor, x, y);
            boolean near = exists && distance <= (s.active ? INACTIVE_RADIUS : ACTIVE_RADIUS);

            boolean travelling = exists && s.travel && !usecode.isParty(s.actor);
            if (travelling && s.daily != null && distance(avatar, s.ax, s.ay) <= INACTIVE_RADIUS) {
                near = true;
            }

            if (exists && usecode.isParty(s.actor) && s.type == FOLLOW) {
                near = true;
            }
            if (!near) {
                if (s.active) {
                    cancel(s);
                    s.active = false;
                }
                if (travelling && distance(avatar, s.ax, s.ay) > INACTIVE_RADIUS
                        && !usecode.scripted(s.actor) && !usecode.cannotAct(s.actor, s.type == SLEEP)) {
                    relocate(s); // Both endpoints are outside the active area.
                }
            } else if (!s.active) {
                s.active = true;
                enqueue(s, partyFollowing(s) ? 0 : s.random.nextDouble() * .5);
            }
        }
    }

    private void cancel(State s) {
        s.order = null;
        if (s.opponent != null) {
            combat.leave(s.actor);
            s.opponent = null;
            s.fleeing = false;
            s.incoming = null;
        }
        events.remove(s);
        s.pending = null;
        s.search = null;
        s.path = null;
        s.walking = false;
        s.retries = 0;
        s.phase = 0;
        s.station = null;
        releaseFurniture(s);
        if ((s.actor.frameIndex & 15) != 13 && !usecode.scripted(s.actor) && usecode.hasCombatant(s.actor)
                && usecode.health(s.actor) > 0) {
            s.motion.stand();
        }
    }

    private void releaseFurniture(State s) {
        if (s.furniture != null) {
            ObjectEntry bed = s.furniture;
            if (s.lying) {
                s.lying = false;
                if (bed.frameIndex >= 4 && bed.frameIndex <= 16 && bed.frameIndex % 2 == 0) {
                    new ActorMotion(world, bed).frame(bed.frameIndex - 1);
                }
                usecode.sleeping(s.actor, false);
                s.motion.stand();
                if (!placeNear(s, s.floorX, s.floorY, s.floorZ, 0, 6)) {
                    placeNear(s, ActorMotion.x(bed), ActorMotion.y(bed), bed.tz, 1, 6);
                }
            }
            furnitureUsers.remove(s.furniture, s);
        }
        s.furniture = null;
    }

    private void enqueue(State s, double delay) {
        events.remove(s); // Exactly one reusable queue entry per NPC; no stale-event accumulation.
        s.due = seconds + Math.max(0, delay);
        events.add(s);
    }

    private void update(State s) {
        if (wakeAt(s.actor) > 0 || usecode.scripted(s.actor) || usecode.cannotAct(s.actor, s.type == SLEEP)) {
            enqueue(s, 1);
            return;
        }
        if (s.type == SIT && usecode.onDeck(s.actor)) {
            enqueue(s, STEP_SECONDS);
            return;
        }
        if (s.opponent != null) {
            updateEncounter(s);
            return;
        }
        if (s.order != null) {
            if (s.retries >= 3) {
                controls.cancel(s.actor);
                changeOpponent(s, null);
            } else if (distance(s.actor, s.order.x, s.order.y) == 0) {
                s.motion.stand();
                controls.cancel(s.actor);
                changeOpponent(s, null);
                activationAt = 0;
            } else if (s.walking) {
                walk(s);
            } else {
                startWalk(s, s.order.x, s.order.y, s.order.z, 0);
            }
            return;
        }
        if (partyFollowing(s) && s.walking && (distance(avatar, s.followX, s.followY) > 2 || avatar.tz != s.followZ
                || distance(s.actor, ActorMotion.x(avatar), ActorMotion.y(avatar)) <= partyDistance(s) && Math.abs(s.actor.tz - avatar.tz) <= 1)) {

            if (s.path == null && s.retries >= 3 && canCatchUp(s)) {
                startCatchUp(s);
                return;
            }
            if (s.path != null || !canCatchUp(s)) {
                s.retries = 0;
            }
            s.search = null;
            s.path = null;
            s.walking = false;
        }
        if (s.actor.npc.generated() && s.type != SLEEP) {
            MonsterData info = world.record(s.actor.shapeIndex).monster;
            if (info != null && info.stationary()) {
                enqueue(s, 5);
                return;
            }
        }
        if (s.walking) {
            walk(s);
            return;
        }
        if (s.travel) {
            if (distance(s.actor, s.ax, s.ay) <= 3 && Math.abs(s.actor.tz - s.az) <= 1) {
                s.travel = false;
                s.motion.stand();
            } else {

                int dx = s.ax - ActorMotion.x(s.actor), dy = s.ay - ActorMotion.y(s.actor);
                int max = Math.max(Math.abs(dx), Math.abs(dy));
                if (max > ACTIVE_RADIUS && !approaching(s)) {
                    startWalk(s, ActorMotion.x(s.actor) + dx * ACTIVE_RADIUS / max,
                            ActorMotion.y(s.actor) + dy * ACTIVE_RADIUS / max, s.actor.tz, 3);
                } else {
                    startWalk(s, s.ax, s.ay, s.az, 3);
                }
                return;
            }
        }
        switch (s.type) {
            case COMBAT:
                if (s.actor.npc.generated()) {
                    roam(s, 4);
                    return;
                }
            case WAIT:
            case STAND:
            case 24:
                s.motion.stand();
                enqueue(s, 2);
                return;
            case FOLLOW:
            case 9:
            case 3:
                follow(s);
                return;
            case 1:
            case 2:
                int direction = s.phase++ % 2 == 0 ? 4 : -4;
                startWalk(s, s.ax + (s.type == 1 ? direction : 0), s.ay + (s.type == 2 ? direction : 0), s.az, 0);
                return;
            case SLEEP:
                if (s.actor.npc.generated()) {
                    usecode.sleeping(s.actor, true);
                    s.motion.frame((s.actor.frameIndex & 48) + 13);
                    enqueue(s, 5);
                    return;
                }
            case SIT:
            case 26:
            case 30:
                furniture(s);
                return;
            case 29:
                patrol(s);
                return;
            case DANCE:
                s.motion.schedulePose(PlayerMovement.standingFrame(Direction.values()[s.phase++ % 8]), 15);
                enqueue(s, .5);
                return;
            case 17: // Graze, occasionally surfacing for fish.
                int phase = s.phase++ % 4;
                if (phase == 0) {
                    roam(s, 5);
                } else {
                    if (phase == 3 || (s.actor.shapeIndex == 509 && s.random.nextInt(12) != 0)) {
                        s.motion.stand();
                    } else {
                        s.motion.frame((s.actor.frameIndex & 48) + 13 + phase);
                    }
                    enqueue(s, .5 + s.random.nextDouble());
                }
                return;
            case 20:
                int dx = ActorMotion.x(s.actor) - ActorMotion.x(avatar),
                 dy = ActorMotion.y(s.actor) - ActorMotion.y(avatar);
                if (Math.max(Math.abs(dx), Math.abs(dy)) < 8) {
                    startWalk(s, ActorMotion.x(s.actor) + Integer.signum(dx == 0 ? 1 : dx) * 4,
                            ActorMotion.y(s.actor) + Integer.signum(dy) * 4, s.actor.tz, 1);
                    return;
                }
                roam(s, 4);
                return;
            default:
                int pose = workPose(s.type, s.phase + 1);
                if (pose >= 0) {
                    work(s, pose);
                } else { // loiter, wander, shop, thief, waiter, children, duel
                    roam(s, s.type == 12 ? 12 : s.type == 25 ? 8 : 4);
                }
        }
    }

    private void scanOpponents() {
        combatAI.beginScan(states);
        boolean threatened = false;
        boolean partyThreatened = false;
        for (State s : states) {
            if (s.type == SIT && usecode.isParty(s.actor) && usecode.barges != null && usecode.barges.moving(s.actor)) {
                if (s.active && s.order == null && usecode.onDeck(s.actor)) {
                    ObjectEntry foe = combatAI.chooseFromDeck(s.actor, s.opponent, combat);
                    if (s.opponent != foe) {
                        changeOpponent(s, foe);
                    }
                    combat.prepare(s.actor, foe);
                    partyThreatened |= foe != null;
                }
                continue;
            }
            if (!s.active || s.order != null || !combatAI.initiates(s.actor)) {
                continue;
            }
            ObjectEntry next = controls != null && controls.retreating() && usecode.isParty(s.actor)
                    ? null : combatAI.choose(s, seconds);
            if (next != s.opponent) {
                changeOpponent(s, next);
            }
            if (usecode.isParty(s.actor) && !combatAI.fleeing(s.actor)) {
                combat.prepare(s.actor, next);
            }
            if (next == avatar) {
                threatened = true;
            }
            if (next != null && (usecode.isParty(next) || usecode.isParty(s.actor))) {
                partyThreatened = true;
            }
        }
        for (State s : states) {
            if (!s.active || combatAI.initiates(s.actor)) {
                continue;
            }
            ObjectEntry next = combatAI.choose(s, seconds);
            if (next != s.opponent) {
                changeOpponent(s, next);
            }
        }
        if (controls != null) {
            controls.encounter(threatened || partyThreatened, controls.autoTarget(combatAI));
            combat.prepare(avatar, controls.engagedOpponent());
        }
        if (threatened || controls != null && controls.engagedOpponent() != null) {
            combat.enter(avatar);
        } else if (avatarThreatened) {
            combat.leave(avatar);
        }
        avatarThreatened = threatened;

    }

    private void changeOpponent(State s, ObjectEntry next) {
        if (s.type == SIT && usecode.onDeck(s.actor)) {
            s.order = null;
            if (s.opponent != null) {
                combat.leave(s.actor);
            }
            s.opponent = next;
            if (next != null) {
                combat.enter(s.actor);
            }
            return;
        }
        cancel(s);
        s.opponent = next;
        if (next != null) {
            combat.enter(s.actor);
        } else if (!usecode.isParty(s.actor) && s.type != COMBAT && distance(s.actor, s.ax, s.ay) > 3) {
            s.travel = true;
        }
        if (s.active) {
            enqueue(s, 0);
        }
    }

    void caughtFleeing(CombatSystem.Strike strike) {
        ObjectEntry target = strike.target;
        State s = byActor.get(target);
        if (s != null && s.opponent != null && s.incoming == null
                && !usecode.isParty(target) && combatAI.fleeing(target)) {
            s.incoming = strike;
        }
    }

    void resetCombatPath(ObjectEntry actor) {
        State s = byActor.get(actor);
        if (s == null) {
            return;
        }
        s.pending = null;
        s.search = null;
        s.path = null;
        s.walking = false;
        s.retries = 0;
        enqueue(s, STEP_SECONDS);
    }

    private void updateEncounter(State s) {
        if (combat.attacking(s.actor)) {
            enqueue(s, STEP_SECONDS);
            return;
        }
        ObjectEntry target = s.opponent;
        if (!combatAI.valid(s.actor, target) || usecode.health(s.actor) <= 0) {
            changeOpponent(s, null);
            return;
        }
        int tx = ActorMotion.x(target), ty = ActorMotion.y(target);
        MonsterData info = world.record(s.actor.shapeIndex).monster;
        boolean stationary = info != null && info.stationary();
        boolean retreat = s.order == null && combatAI.fleeing(s.actor);

        if (retreat && s.incoming != null && combat.pending(s.incoming)) {
            enqueue(s, STEP_SECONDS / 2);
            return;
        }
        if (s.fleeing != retreat || (!retreat && s.walking && (distance(target, s.gx, s.gy) > 2 || s.gz != target.tz))) {
            s.path = null;
            s.walking = false;
            s.retries = 0;
        }
        s.fleeing = retreat;
        if (retreat && combat.monsterAction(s.actor, target, world, true)) {
            resetCombatPath(s.actor);
            return;
        }
        if (usecode.isParty(s.actor) && s.order == null && !usecode.onDeck(s.actor)
                && partyPosition(s, target, retreat)) {
            return;
        }
        if (stationary || !retreat && combat.inReach(world, s.actor, target)) {
            s.walking = false;
            s.path = null;
            s.motion.face(tx, ty);
            enqueue(s, STEP_SECONDS);
        } else if (s.retries >= 3) {
            if (s.order != null) {
                controls.cancel(s.actor);
            }
            s.unreachable = target;
            s.retryAt = seconds + 5;
            changeOpponent(s, null);
        } else if (s.path != null && s.pathIndex < s.path.size()) {
            walk(s);
        } else if (retreat) {
            int x = ActorMotion.x(s.actor), y = ActorMotion.y(s.actor);
            int dx = Integer.signum(x - tx), dy = Integer.signum(y - ty);
            if (dx == 0 || s.retries > 0) {
                dx = s.random.nextBoolean() ? 1 : -1;
            }
            if (dy == 0 || s.retries > 0) {
                dy = s.random.nextBoolean() ? 1 : -1;
            }
            startWalk(s, x + dx * (8 + s.random.nextInt(8)), y + dy * (8 + s.random.nextInt(8)), s.actor.tz, 2);
        } else {

            int reach = usecode.isParty(s.actor) || info != null && info.swimOnly()
                    ? combat.approachRange(s.actor, target) : 1;
            startWalk(s, tx, ty, target.tz, reach);
            s.search.opponent = target;
            s.search.flankPartner = combatAI.flankPartner(s.actor, target);
        }
    }

    private boolean partyPosition(State s, ObjectEntry target, boolean retreat) {
        int d = CombatAI.distance(s.actor, target);
        if (!retreat && (d > 2 || seconds < s.repositionAt || combat.ready(s.actor)
                || combat.approachRange(s.actor, target) < 4)) {
            return false;
        }
        int x = ActorMotion.x(s.actor), y = ActorMotion.y(s.actor);
        int best = Integer.MIN_VALUE, bx = x, by = y, bz = s.actor.tz;
        if (d < (retreat ? 6 : 3)) {
            for (Direction dir : Direction.values()) {
                int tx = x + dir.dx, ty = y + dir.dy;
                int away = distance(target, tx, ty), home = distance(avatar, tx, ty);

                int separation = Math.abs(tx - ActorMotion.x(target)) + Math.abs(ty - ActorMotion.y(target));
                int oldSeparation = Math.abs(x - ActorMotion.x(target)) + Math.abs(y - ActorMotion.y(target));
                if (home > 8 || away < d || away == d && separation <= oldSeparation) {
                    continue;
                }
                int z = s.motion.walkingLift(x, y, s.actor.tz, tx, ty, null);
                if (z < 0 || !retreat && !world.canSeeActorFrom(s.actor, target, away, tx, ty, z)) {
                    continue;
                }
                int score = away * 16 - home * 2 - Math.abs(dir.dx) - Math.abs(dir.dy);
                if (score > best) {
                    best = score;
                    bx = tx;
                    by = ty;
                    bz = z;
                }
            }
        }
        if (best != Integer.MIN_VALUE && s.motion.step(bx, by, bz)) {
            s.repositionAt = seconds + 1.5;
            resetCombatPath(s.actor);
            return true;
        }
        if (!retreat) {
            return false;
        }
        s.motion.stand();
        resetCombatPath(s.actor);
        return true;
    }

    private boolean approaching(State s) {
        return s.travel && s.daily != null && s.opponent == null && s.order == null && !usecode.isParty(s.actor)
                && distance(s.actor, ActorMotion.x(avatar), ActorMotion.y(avatar)) > INACTIVE_RADIUS
                && distance(avatar, s.ax, s.ay) <= INACTIVE_RADIUS;
    }

    private void processCompletedPaths() {
        completed.clear();
        while (completed.size() < RESULT_BUDGET) {
            var result = planner.poll();
            if (result == null) {
                break;
            }
            completed.add(result);
        }
        if (completed.isEmpty()) {
            return;
        }
        completed.sort(Comparator.comparingInt(r -> r.request.npcId));
        for (var result : completed) {
            var r = result.request;
            State s = outstanding.remove(r.npcId);
            if (s == null || s.pending != r) {
                continue;
            }
            s.pending = null;
            if (!s.active || s.actor.currentChunk == null || usecode.isDead(s.actor)) {
                continue;
            }
            if (s.actor.hidden || usecode.scripted(s.actor) || usecode.cannotAct(s.actor, s.type == SLEEP)
                    || wakeAt(s.actor) > 0 || ActorMotion.x(s.actor) != r.startX
                    || ActorMotion.y(s.actor) != r.startY || s.actor.tz != r.startZ
                    || s.gx != r.goalX || s.gy != r.goalY || s.gz != r.goalZ) {
                s.walking = false;
                enqueue(s, STEP_SECONDS);
            } else if (result.path == null) {
                startLiveSearch(s);
            } else if (r.radius > 0) {
                finishApproach(s, result.path);
            } else {
                s.path = result.path;
                enqueue(s, 0);
            }
        }
    }

    private void finishApproach(State s, List<NpcPathfinder.PathStep> route) {

        if (approaching(s) && route != null && !route.isEmpty() && !s.actor.hidden
                && !usecode.scripted(s.actor) && !usecode.cannotAct(s.actor, s.type == SLEEP)
                && wakeAt(s.actor) <= 0 && offscreen(ActorMotion.x(s.actor), ActorMotion.y(s.actor), s.actor.tz)) {
            var entry = route.get(0);
            if (offscreen(entry.x, entry.y, entry.z)
                    && s.motion.walkingLift(entry.x, entry.y, entry.z, entry.x, entry.y, null) == entry.z
                    && s.motion.move(entry.x, entry.y, entry.z)) {
                s.path = route;
                s.pathIndex = 1;
                enqueue(s, 0);
                return;
            }
        }
        s.walking = false;
        // A crowded edge may be temporarily blocked. Back off after repeated
        // failures instead of moving the NPC directly onto a visible target.
        if (++s.retries >= 3) {
            s.retries = 0;
            enqueue(s, 5);
        } else {
            enqueue(s, .5);
        }
    }

    private void startWalk(State s, int x, int y, int z, int tolerance) {
        if ((s.actor.frameIndex & 15) == 13) {
            usecode.sleeping(s.actor, false);
            s.motion.stand();
        }
        s.gx = x;
        s.gy = y;
        s.gz = z;
        s.tolerance = tolerance;
        s.walking = true;
        s.path = null;
        s.pathIndex = 0;

        if (s.retries == 0 && s.daily != null && s.furniture == null && s.order == null && s.opponent == null
                && !usecode.isParty(s.actor) && !s.actor.npc.generated() && !outstanding.containsKey(s.actor.npc.id)) {
            var shape = world.record(s.actor.shapeIndex);
            var request = new NpcTaskExecutor.Request(s.actor.npc.id, ActorMotion.x(s.actor), ActorMotion.y(s.actor),
                    s.actor.tz, x, y, z, tolerance, shape.get3dXtiles(0), shape.get3dYtiles(0),
                    Math.max(1, shape.get3dHeight()), ActorMotion.x(avatar), ActorMotion.y(avatar),
                    approaching(s) ? GameScreen.OFFSCREEN_RADIUS + 1 : 0);
            if (planner.submit(request)) {
                s.pending = request;
                outstanding.put(request.npcId, s);
            }

            enqueue(s, .5);
            return;
        }
        startLiveSearch(s);
    }

    private void startLiveSearch(State s) {
        events.remove(s);
        if (approaching(s)) {
            s.search = new NpcPathfinder(world, s.motion, s.ax, s.ay, s.az, 3,
                    GameScreen.OFFSCREEN_RADIUS + 1, ActorMotion.x(avatar), ActorMotion.y(avatar));
            return;
        }
        s.search = s.type == SLEEP && s.furniture != null ? new NpcPathfinder(world, s.motion, s.furniture)
                : new NpcPathfinder(world, s.motion, s.gx, s.gy, s.gz, s.tolerance);
    }

    private void walk(State s) {
        if (s.pending != null) {
            s.pending = null;
            startLiveSearch(s);
            return;
        }
        if (s.search != null) {
            return;
        }
        if (s.path == null) {
            s.walking = false;
            if (s.retries >= 3) {
                s.retries = 0;
                if (canCatchUp(s)) {
                    startCatchUp(s);
                    return;
                }
                releaseFurniture(s);

                if (s.travel && s.daily != null && s.type == s.daily.type && !usecode.isParty(s.actor)
                        && s.opponent == null && s.order == null
                        && offscreen(ActorMotion.x(s.actor), ActorMotion.y(s.actor), s.actor.tz)) {
                    relocate(s);
                    if (!s.travel) {
                        enqueue(s, 0);
                        return;
                    }
                }
                enqueue(s, partyFollowing(s) ? .5 : 5);
                return;
            }
            startWalk(s, s.gx, s.gy, s.gz, s.tolerance);
            return;
        }
        if (s.pathIndex == s.path.size()) {
            s.path = null;
            s.walking = false;
            s.retries = 0;
            s.motion.stand();
            if (partyFollowing(s)) {
                follow(s);
                return;
            }
            enqueue(s, s.travel ? .1 : .5 + s.random.nextDouble() * 1.5);
            return;
        }
        NpcPathfinder.PathStep next = s.path.get(s.pathIndex);
        if (s.motion.walkingLift(ActorMotion.x(s.actor), ActorMotion.y(s.actor), s.actor.tz, next.x, next.y, null) < 0) {
            ObjectEntry door = NpcPathfinder.doorAt(world, next.x, next.y, s.actor.tz);
            if (door != null && distance(s.actor, ActorMotion.x(door), ActorMotion.y(door)) <= 8) {
                doors.toggle(door, ActorMotion.x(s.actor), ActorMotion.y(s.actor), s.actor.tz, Math.max(1, world.record(s.actor.shapeIndex).get3dHeight()));
            }
        }
        if (s.motion.step(next.x, next.y, next.z)) {
            s.pathIndex++;
            if (s.opponent != null) {
                s.retries = 0;
            }
            s.incoming = null;
            boolean fleeingEnemy = s.fleeing && !usecode.isParty(s.actor);
            enqueue(s, partyFollowing(s) ? partyStepDelay(s) : fleeingEnemy ? FLEE_STEP_SECONDS : STEP_SECONDS);
        } else {
            s.path = null;
            s.retries++;
            enqueue(s, partyFollowing(s) ? .1 : .5 + s.random.nextDouble());
        }
    }

    private boolean offscreen(int x, int y, int z) {
        int lift = (z - avatar.tz) / 2;
        return distance(avatar, x - lift, y - lift) >= GameScreen.OFFSCREEN_RADIUS;
    }

    private boolean canCatchUp(State s) {
        return partyFollowing(s) && s.active && !s.actor.hidden && s.actor.currentChunk != null
                && offscreen(ActorMotion.x(s.actor), ActorMotion.y(s.actor), s.actor.tz)
                && !usecode.cannotAct(s.actor, false) && !usecode.scripted(s.actor) && wakeAt(s.actor) <= 0
                && !combat.attacking(s.actor) && (controls == null || controls.order(s.actor) == null)
                && (usecode.barges == null || !usecode.barges.driving() && !usecode.barges.boardingShip());
    }

    private void startCatchUp(State s) {
        s.followX = ActorMotion.x(avatar);
        s.followY = ActorMotion.y(avatar);
        s.followZ = avatar.tz;
        s.walking = true;
        s.path = null;
        s.pathIndex = 0;
        s.retries = 0;
        s.search = new NpcPathfinder(world, s.motion, s.followX, s.followY, s.followZ, 3,
                GameScreen.OFFSCREEN_RADIUS + 1);
    }

    private void finishCatchUp(State s) {
        List<NpcPathfinder.PathStep> route = s.search.path;
        s.search = null;
        s.walking = false;

        if (canCatchUp(s) && avatar.tz == s.followZ) {
            if (route != null) {
                NpcPathfinder.PathStep entry = route.get(0);
                if (offscreen(entry.x, entry.y, entry.z)
                        && s.motion.walkingLift(entry.x, entry.y, entry.z, entry.x, entry.y, null) == entry.z
                        && s.motion.move(entry.x, entry.y, entry.z)) {
                    s.path = route;
                    s.pathIndex = 1;
                    s.walking = true;
                    s.gx = s.followX;
                    s.gy = s.followY;
                    s.gz = s.followZ;
                    s.tolerance = 3;
                }
            } else if (distance(avatar, s.followX, s.followY) <= 2
                    && placeNear(s, ActorMotion.x(avatar), ActorMotion.y(avatar), avatar.tz, 1, 2)) {
                s.motion.stand();
            }
        }
        enqueue(s, s.walking ? 0 : .5);
    }

    private void follow(State s) {
        if (avatar == null) {
            enqueue(s, 1);
            return;
        }
        int distance = distance(s.actor, ActorMotion.x(avatar), ActorMotion.y(avatar));
        boolean party = partyFollowing(s);
        int tolerance = s.type == 3 ? 3 : party ? partyDistance(s) : 2;
        if (distance > GameScreen.VIEW_TILES * 3 / 2 && canCatchUp(s)
                && (controls == null || controls.order(avatar) == null)) {
            startCatchUp(s);
            return;
        }
        if (party && stepIntoFormation(s)) {
            s.retries = 0;
            enqueue(s, partyStepDelay(s));
            return;
        }
        if (distance > tolerance || party && Math.abs(s.actor.tz - avatar.tz) > 1) {
            int dx = ActorMotion.x(avatar) - ActorMotion.x(s.actor), dy = ActorMotion.y(avatar) - ActorMotion.y(s.actor);
            s.followX = ActorMotion.x(avatar);
            s.followY = ActorMotion.y(avatar);
            s.followZ = avatar.tz;
            // A blocked flank should not force a detour to an unreachable slot.
            int length = Math.max(Math.abs(dx), Math.abs(dy));
            startWalk(s, length > 40 ? ActorMotion.x(s.actor) + dx * 40 / length : ActorMotion.x(avatar),
                    length > 40 ? ActorMotion.y(s.actor) + dy * 40 / length : ActorMotion.y(avatar), avatar.tz, tolerance);
        } else {
            s.motion.face(ActorMotion.x(avatar), ActorMotion.y(avatar));
            if (s.type == 3 && !s.talked && Math.abs(s.actor.tz - avatar.tz) <= 1) {
                s.talked = true;
                usecode.trigger(s.actor, Usecode.DOUBLE_CLICK);
            }
            enqueue(s, party ? PlayerMovement.STEP_SECONDS : .5);
        }
    }

    private boolean partyFollowing(State s) {
        return s.order == null && s.opponent == null && s.type == FOLLOW && usecode.isParty(s.actor);
    }

    private int[] formationSlot(State s) {
        int index = Math.max(0, partyFollowers.indexOf(s));
        return FORMATION[index % FORMATION.length];
    }

    private int partyDistance(State s) {
        return formationSlot(s)[1];
    }

    private boolean stepIntoFormation(State s) {
        int[] slot = formationSlot(s);
        int right = slot[0], behind = slot[1];
        int dx = ActorMotion.x(avatar) - ActorMotion.x(s.actor);
        int dy = ActorMotion.y(avatar) - ActorMotion.y(s.actor);

        switch (avatar.frameIndex & 48) {
            case 48:
                dx -= behind;
                dy += right;
                break; // east
            case 16:
                dx -= right;
                dy -= behind;
                break; // south
            case 32:
                dx += behind;
                dy -= right;
                break; // west
            default:
                dx += right;
                dy += behind;
                break; // north
        }
        int sx = Integer.signum(dx), sy = Integer.signum(dy);
        if (sx == 0 && sy == 0) {
            return false;
        }
        if (tryPartyStep(s, sx, sy)) {
            return true;
        }
        // Slide along an obstacle while still making progress toward the slot.
        if (sx == 0 || sy == 0) {
            return false;
        }
        return Math.abs(dx) >= Math.abs(dy)
                ? tryPartyStep(s, sx, 0) || tryPartyStep(s, 0, sy)
                : tryPartyStep(s, 0, sy) || tryPartyStep(s, sx, 0);
    }

    private boolean tryPartyStep(State s, int dx, int dy) {
        int x = ActorMotion.x(s.actor), y = ActorMotion.y(s.actor);
        int lift = s.motion.walkingLift(x, y, s.actor.tz, x + dx, y + dy, null);
        return s.motion.step(x + dx, y + dy, lift < 0 ? s.actor.tz : lift);
    }

    private double partyStepDelay(State s) {
        return distance(s.actor, ActorMotion.x(avatar), ActorMotion.y(avatar)) >= partyDistance(s) + 3
                ? PlayerMovement.STEP_SECONDS - .02 : PlayerMovement.STEP_SECONDS;
    }

    private void roam(State s, int radius) {
        startWalk(s, s.ax + s.random.nextInt(2 * radius + 1) - radius,
                s.ay + s.random.nextInt(2 * radius + 1) - radius, s.az, 0);
    }

    private static int workPose(int type, int phase) {
        switch (type) {
            case 5:
                return 3;
            case 6:
                return 12;
            case 28:
                return 14;
            case 8:
            case 13:
            case 18:
            case 19:
            case 21:
                return phase % 2 == 0 ? 4 : 6;
            default:
                return -1;
        }
    }

    private void work(State s, int pose) {

        if (s.station == null || s.station.currentChunk == null) {
            for (ObjectEntry o : nearby(s.ax, s.ay, 16)) {
                if (workstation(s.type, o.shapeIndex) && (s.station == null
                        || distance(o, s.ax, s.ay) < distance(s.station, s.ax, s.ay))) {
                    s.station = o;
                }
            }
        }
        if (s.station != null) {
            int x = ActorMotion.x(s.station), y = ActorMotion.y(s.station);
            ShapeRecord r = world.record(s.station.shapeIndex);
            int left = x - r.get3dXtiles(s.station.frameIndex), top = y - r.get3dYtiles(s.station.frameIndex);
            int standX = Math.max(left, Math.min(x + 1, ActorMotion.x(s.actor)));
            int standY = Math.max(top, Math.min(y + 1, ActorMotion.y(s.actor)));
            if (standX > left && standX <= x && standY > top && standY <= y) {
                if (Math.abs(standX - left) < Math.abs(standY - top)) {
                    standX = left;
                } else {
                    standY = top;
                }
            }
            if (distance(s.actor, standX, standY) > 0) {
                startWalk(s, standX, standY, s.az, 0);
                return;
            }
            s.motion.face(x, y);
        } else if (s.phase % 4 == 0) {
            s.phase++;
            roam(s, s.type == 6 ? 5 : 2);
            return;
        }
        s.phase++;
        s.motion.schedulePose(s.actor.frameIndex & 48, pose);
        enqueue(s, .6 + s.random.nextDouble());
    }

    private static boolean workstation(int type, int shape) {
        switch (type) {
            case 13:
                return shape == 991 || shape == 739 || shape == 431; // anvil, firepit, bellows
            case 18:
                return shape == 664 || shape == 831; // stove, oven
            case 19:
                return shape == 651 || shape == 261; // spinning wheel, loom
            case 21:
                return shape == 995; // cauldron
            case 28:
                return shape == 697; // podium
            default:
                return false;
        }
    }

    private ObjectEntry bedTop(ObjectEntry bed) {
        if (bed.frameIndex >= 3) {
            return bed;
        }
        for (ObjectEntry top : nearby(ActorMotion.x(bed), ActorMotion.y(bed), 1)) {
            if (top.shapeIndex == bed.shapeIndex && top.tz / 5 == bed.tz / 5
                    && top.frameIndex >= 3 && top.frameIndex <= 16) {
                return top;
            }
        }
        return bed;
    }

    private void furniture(State s) {
        boolean sleep = s.type == SLEEP;
        if (s.furniture == null || s.furniture.currentChunk == null
                || distance(s.furniture, s.ax, s.ay) > 24 && !(s.type == SIT && usecode.isParty(s.actor))) {
            releaseFurniture(s);
            for (ObjectEntry object : nearby(s.ax, s.ay, 24)) {
                int shape = object.shapeIndex;
                boolean matches = sleep ? shape == 696 || shape == 1011 || shape == 363 || shape == 312 : shape == 873 || shape == 292;
                if (!matches) {
                    continue;
                }
                if (sleep) {
                    object = bedTop(object);
                }
                if (furnitureUsers.containsKey(object) || occupiedFurniture(object, s, sleep)
                        || Math.abs(object.tz - s.actor.tz) > 5) {
                    continue;
                }
                if (s.furniture == null || distance(object, s.ax, s.ay) < distance(s.furniture, s.ax, s.ay)) {
                    s.furniture = object;
                }
            }
            if (s.furniture != null) {
                furnitureUsers.put(s.furniture, s);
            }
        }
        if (s.furniture == null) {
            if (sleep && s.motion.frame((s.actor.frameIndex & 48) + 13)) {
                usecode.sleeping(s.actor, true);
            } else {
                s.motion.stand();
            }
            enqueue(s, 5);
            return;
        }
        ObjectEntry f = s.furniture;
        int x = sleep ? ActorMotion.x(f) : seatX(f), y = sleep ? ActorMotion.y(f) : seatY(f);
        if (sleep) {
            if (!s.lying && !NpcPathfinder.besideBed(world, f, ActorMotion.x(s.actor), ActorMotion.y(s.actor), s.actor.tz)) {
                startWalk(s, x, y, f.tz, 1);
                return;
            }
            if (!s.lying && (!world.canReach(s.actor, f) || occupiedFurniture(f, s, true) || !lieDown(s))) {
                releaseFurniture(s);
            }
        } else {
            if (distance(s.actor, x, y) > 0) {
                startWalk(s, x, y, f.tz, 0);
                return;
            }
            s.motion.frame(seatFrame(f));
        }
        enqueue(s, 3);
    }

    private boolean lieDown(State s) {
        ObjectEntry bed = s.furniture;
        int facing = bed.shapeIndex == 696 || bed.shapeIndex == 363 ? 32 : 0;
        if (!s.motion.frame(facing + 13)) {
            return false;
        }
        s.floorX = ActorMotion.x(s.actor);
        s.floorY = ActorMotion.y(s.actor);
        s.floorZ = s.actor.tz;
        s.lying = true;
        if (bed.frameIndex >= 3 && bed.frameIndex < 16 && bed.frameIndex % 2 == 1) {
            new ActorMotion(world, bed).frame(bed.frameIndex + 1);
        }
        boolean covers = bed.frameIndex >= 4 && bed.frameIndex <= 16 && bed.frameIndex % 2 == 0;
        int lift = bed.tz + (covers ? 0 : world.record(bed.shapeIndex).get3dHeight());
        usecode.sleeping(s.actor, true);
        s.motion.move(ActorMotion.x(bed), ActorMotion.y(bed), lift);
        return true;
    }

    private boolean occupiedFurniture(ObjectEntry furniture, State user, boolean bed) {
        int x = bed ? ActorMotion.x(furniture) : seatX(furniture);
        int y = bed ? ActorMotion.y(furniture) : seatY(furniture);
        ShapeRecord shape = world.record(furniture.shapeIndex);
        int width = bed ? shape.get3dXtiles(furniture.frameIndex) : 1;
        int depth = bed ? shape.get3dYtiles(furniture.frameIndex) : 1;
        for (ObjectEntry other : roster) {
            if (other != user.actor && other.currentChunk != null && ActorMotion.x(other) <= x && ActorMotion.x(other) > x - width
                    && ActorMotion.y(other) <= y && ActorMotion.y(other) > y - depth && other.tz / 5 == furniture.tz / 5) {
                return true;
            }
        }
        return false;
    }

    private void patrol(State s) {
        List<ObjectEntry> markers = new ArrayList<>();
        for (ObjectEntry o : nearby(ActorMotion.x(s.actor), ActorMotion.y(s.actor), 25)) {
            if (o.shapeIndex == 607) {
                markers.add(o);
            }
        }
        markers.sort(Comparator.comparingInt(o -> o.frameIndex));
        if (markers.isEmpty()) {
            roam(s, 4);
            return;
        }
        ObjectEntry target = null;
        for (ObjectEntry o : markers) {
            if (o.frameIndex == s.patrol) {
                target = o;
                break;
            }
        }
        if (target == null) {
            s.patrolDirection = -s.patrolDirection;
            s.patrol = Math.max(0, s.patrol + s.patrolDirection);
            enqueue(s, 1);
            return;
        }
        if (distance(s.actor, ActorMotion.x(target), ActorMotion.y(target)) <= 1) {
            s.patrol += s.patrolDirection;
            enqueue(s, 1);
            return;
        }
        startWalk(s, ActorMotion.x(target), ActorMotion.y(target), target.tz, 1);
    }

    private List<ObjectEntry> nearby(int x, int y, int radius) {
        List<ObjectEntry> result = new ArrayList<>();
        for (int cy = Math.max(0, y - radius) / 16; cy <= (y + radius) / 16; cy++) {
            for (int cx = Math.max(0, x - radius) / 16; cx <= (x + radius) / 16; cx++) {
                Chunk chunk = world.chunkAt(cx, cy);
                if (chunk != null) {
                    for (ObjectEntry o : chunk.objects) {
                        if (o.owner == null && distance(o, x, y) <= radius) {
                            result.add(o);
                        }
                    }
                }
            }
        }
        return result;
    }

    void partyArrived() {
        if (controls != null) {
            controls.partyArrived();
        }
        combat.leave(avatar);
        avatarThreatened = false;
        activationAt = 0;
        teleportCompanions(true);
    }

    void teleportCompanions() {
        teleportCompanions(false);
    }

    private void teleportCompanions(boolean checkStatus) {
        int x = ActorMotion.x(avatar), y = ActorMotion.y(avatar);
        for (State s : partyFollowers) {
            if (usecode.isDead(s.actor) || checkStatus && (s.type == WAIT || usecode.cannotAct(s.actor, false))) {
                continue;
            }
            if (!placeNear(s, x, y, avatar.tz, 1, checkStatus ? 8 : 6)) {
                if (checkStatus) {
                    continue;
                }
                s.motion.move(x, y, avatar.tz);
            }
            setSchedule(s.actor, s.type);
        }
    }

    private void relocate(State s) {
        if (placeNear(s, s.ax, s.ay, s.az, 0, 3)) {
            s.motion.stand();
            s.travel = false;
        }
    }

    private boolean placeNear(State s, int cx, int cy, int lift, int first, int last) {
        for (int radius = first; radius <= last; radius++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) {
                        continue;
                    }
                    int x = cx + dx, y = cy + dy;
                    int z = s.motion.walkingLift(x, y, lift, x, y, null);
                    if (z >= 0 && s.motion.move(x, y, z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static int distance(ObjectEntry actor, int x, int y) {
        return Math.max(Math.abs(ActorMotion.x(actor) - x), Math.abs(ActorMotion.y(actor) - y));
    }

    void capture(SaveGame.World world, java.util.BitSet visited) {
        world.seconds = seconds;
        world.initialMinutes = initialMinutes;
        for (State s : states) {
            SaveGame.Activity a = new SaveGame.Activity();
            a.actor = SaveGame.id(s.actor, visited);
            a.type = s.type;
            a.x = s.ax;
            a.y = s.ay;
            a.z = s.az;
            a.active = s.active;
            a.due = s.due;
            a.travel = s.travel;
            a.talked = s.talked;
            a.phase = s.phase;
            a.patrol = s.patrol;
            a.direction = s.patrolDirection;
            a.retries = s.retries;
            a.floorX = s.floorX;
            a.floorY = s.floorY;
            a.floorZ = s.floorZ;
            a.furniture = SaveGame.id(s.furniture, visited);
            a.station = SaveGame.id(s.station, visited);
            world.activities.add(a);
        }
    }

    void restore(SaveGame save) {
        combat.clear();
        for (State s : outstanding.values()) {
            s.pending = null;
        }
        seconds = save.world.seconds;
        initialMinutes = save.world.initialMinutes;
        SaveGame.require(Double.isFinite(seconds) && seconds >= 0 && initialMinutes >= 0, "Invalid clock");
        previousPeriod = gameMinutes() / 180;
        partyFollowers.clear();
        java.util.BitSet seen = new java.util.BitSet();
        for (SaveGame.Activity a : save.world.activities) {
            State s = byActor.get(save.object(a.actor));
            SaveGame.require(s != null && !seen.get(a.actor) && Double.isFinite(a.due), "Invalid NPC activity");
            seen.set(a.actor);
            s.daily = schedules.at(s.actor.npc.id, previousPeriod % 8);
            s.type = a.type;
            // Repair saved placeholder poses before the first render, leaving other frames alone.
            int pose = s.type == DANCE ? 15 : workPose(s.type, a.phase);
            if ((s.actor.frameIndex & 15) == pose) {
                s.motion.schedulePose(s.actor.frameIndex & 48, pose);
            }
            s.ax = a.x;
            s.ay = a.y;
            s.az = a.z;
            s.travel = a.travel;
            s.talked = a.talked;
            s.phase = a.phase;
            s.patrol = a.patrol;
            s.patrolDirection = a.direction;
            s.retries = a.retries;
            s.furniture = save.object(a.furniture);
            s.lying = s.furniture != null && s.type == SLEEP && (s.actor.frameIndex & 15) == 13;
            s.floorX = s.lying && a.floorX == 0 && a.floorY == 0 ? ActorMotion.x(s.furniture) : a.floorX;
            s.floorY = s.lying && a.floorX == 0 && a.floorY == 0 ? ActorMotion.y(s.furniture) : a.floorY;
            s.floorZ = a.floorZ;
            s.station = save.object(a.station);
            if (s.furniture != null) {
                furnitureUsers.put(s.furniture, s);
            }
            if (usecode.isParty(s.actor) && !usecode.isDead(s.actor)) {
                partyFollowers.add(s);
            }
            s.active = a.active;
            if (s.active) {
                enqueue(s, Math.max(0, a.due - seconds));
            }
        }
        SaveGame.require(seen.cardinality() == states.size(), "Missing NPC activities");
        releaseStrandedPassengers();
    }

}
