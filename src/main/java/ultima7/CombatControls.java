package ultima7;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;
import ultima7.GameData.ObjectEntry;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

final class CombatControls {

    private static final int RETREAT_DISTANCE = 6;

    static final class Order {

        final ObjectEntry target;
        final int x, y, z;
        final SpellCasting magic;
        final int spell;

        Order(ObjectEntry target, int x, int y, int z, SpellCasting magic, int spell) {
            this.target = target;
            this.x = x;
            this.y = y;
            this.z = z;
            this.magic = magic;
            this.spell = spell;
        }

    }

    final ObjectEntry avatar;
    private final UsecodeWorld world;
    private final NpcSimulation simulation;
    private final PlayerMovement movement;
    private final WorldCollision map;
    private final Consumer<String> message;
    private final Map<ObjectEntry, Order> orders = new IdentityHashMap<>();
    private final Map<ObjectEntry, Integer> health = new IdentityHashMap<>();
    boolean active;
    private boolean manual, retreat, disengage;
    ObjectEntry member, target;
    private ObjectEntry automatic, unreachable;
    private double retryAt;
    private NpcPathfinder path;
    private int pathIndex, goalX, goalY, retries;

    CombatControls(UsecodeWorld world, NpcSimulation sim, PlayerMovement movement,
            WorldCollision map, Consumer<String> message) {
        this.world = world;
        this.simulation = sim;
        this.movement = movement;
        this.map = map;
        this.message = message;
        avatar = member = world.actor(-356);
        sim.controls = this;
    }

    boolean paused() {
        return manual;
    }

    void partyArrived() {
        movement.syncFromScript();
        reset();
    }

    void reset() {
        movement.clearInput();
        active = manual = retreat = disengage = false;
        member = avatar;
        target = automatic = unreachable = null;
        orders.clear();
        path = null;
        simulation.releaseOrders();
        health.clear();
    }

    void togglePause() {
        movement.clearInput();
        manual = !manual;
    }

    boolean retreating() {
        return retreat;
    }

    void encounter(boolean danger, ObjectEntry foe) {
        active = danger || foe != null || orders.values().stream().anyMatch(o -> o.target != null && o.magic == null);
        if (!active && orders.get(member) == null) {
            member = avatar;
        }
        if (automatic != foe) {
            automatic = foe;
            if (order(avatar) == null) {
                path = null;
                retries = 0;
            }
        }
    }

    ObjectEntry autoTarget(CombatAI ai) {
        if (world.barges != null && world.barges.driving()) {
            Order order = order(avatar);
            if (!world.onDeck(avatar) || order != null && order.target != null) return null;
            return ai.chooseFromDeck(avatar, automatic, simulation.combat);
        }
        if (retreat || movement.hasInput() || order(avatar) != null || world.cannotAct(avatar, false)
                || avatar.hidden) {
            return null;
        }
        if (world.scripted(avatar)) return world.casting(avatar) && enemy(avatar, automatic) ? automatic : null;
        return ai.chooseAvatar(automatic, simulation.elapsedSeconds() < retryAt ? unreachable : null);
    }

    void checkHealth(ObjectEntry actor) {
        int hp = world.health(actor);
        Integer old = health.put(actor, hp);
        if (!active || old == null || hp >= old || paused()) {
            return;
        }
        int max = world.actorProperties(actor)[0];
        if (hp <= 0 && old > 0 || hp * 4 <= max && old * 4 > max) {
            message.accept(name(actor) + (hp <= 0 ? " is down" : " is critically injured"));
        }
    }

    private String name(ObjectEntry actor) {
        return actor == avatar ? "Avatar" : UsecodeWorld.name(actor);
    }

    boolean ally(ObjectEntry actor) {
        return actor == avatar || world.isParty(actor) && world.combatAlignment(actor) == CombatAI.GOOD;
    }

    boolean enemy(ObjectEntry actor, ObjectEntry other) {
        return other != null && !ally(other) && simulation.validOpponent(actor, other);
    }

    void select(ObjectEntry actor) {
        if (!world.hasCombatant(actor)) {
            return;
        }
        if (ally(actor)) {
            member = actor;
            Order current = order(actor);
            target = current == null || current.magic != null ? null : current.target;
        } else if (enemy(member, actor)) {
            target = actor;
            put(member, new Order(actor, 0, 0, 0, null, -1));
            active = true;
        } else {
            message.accept("That character is not an opponent.");
        }
    }

    void move(int x, int y) {
        target = null;
        ObjectEntry mover = world.barges != null && world.barges.driving() ? avatar : member;
        put(mover, new Order(null, x, y, mover.tz, null, -1));
    }

    void queueTile(SpellCasting magic, int id, int x, int y, int z) {
        queueCast(new Order(null, x, y, z, magic, id));
    }

    void queueSpell(SpellCasting magic, int id, ObjectEntry recipient) {
        queueCast(new Order(recipient, 0, 0, 0, magic, id));
    }

    private void queueCast(Order order) {
        member = order.magic.inventory.holder;
        target = null;
        put(member, order);
    }

    private void put(ObjectEntry actor, Order order) {
        if (world.health(actor) <= 0 || world.cannotAct(actor, false)) {
            message.accept(name(actor) + " cannot act.");
            return;
        }
        if (actor == avatar) {
            if (order.target != null || !world.onDeck(actor)) automatic = null;
            retreat = active && !world.onDeck(actor) && order.magic == null && order.target == null
                    && Math.max(Math.abs(order.x - x(avatar)), Math.abs(order.y - y(avatar))) >= RETREAT_DISTANCE;
            disengage = retreat;
            if (retreat) {
                orders.clear();
            }
            movement.clearInput();
            path = null;
            retries = 0;
        }
        orders.put(actor, order);
    }

    Order order(ObjectEntry actor) {
        return orders.get(actor);
    }

    Iterable<Order> orders() {
        return orders.values();
    }

    void cancel(ObjectEntry actor) {
        orders.remove(actor);
        if (actor == avatar) {
            automatic = null;
            retreat = disengage = false;
            path = null;
        }
        if (actor == member) {
            target = null;
        }
    }

    void clearSelection() {
        cancel(member);
        member = avatar;
        target = null;
    }

    void dropOrdersFor(ObjectEntry actor) {
        if (actor == automatic || actor == avatar) {
            automatic = null;
        }
        if (actor == avatar) {
            retreat = disengage = false;
        }
        orders.entrySet().removeIf(e -> e.getKey() == actor || e.getValue().target == actor && e.getValue().magic == null);
        if (target == actor || member == actor) {
            target = null;
        }
        if (member == actor) {
            member = avatar;
        }
        if (actor == avatar) {
            movement.clearInput();
        }
    }

    void update() {
        if (paused()) {
            return;
        }
        if (disengage) {
            simulation.releaseOrders();
            disengage = false;
        }
        if (!world.hasCombatant(member) || !ally(member)) {
            member = avatar;
        }
        if (target != null && !enemy(member, target)) {
            target = null;
        }
        orders.entrySet().removeIf(entry -> {
            ObjectEntry actor = entry.getKey();
            Order order = entry.getValue();
            return !world.hasCombatant(actor) || !ally(actor) || world.health(actor) <= 0
                    || order.magic == null && order.target != null && !enemy(actor, order.target);
        });
        if (automatic != null && (!enemy(avatar, automatic) || movement.hasInput() && !world.onDeck(avatar))) {
            automatic = null;
        }
        // Resolve casts before the simulation treats companion orders as movement or attacks.
        // Casting may change orders, so take a stable party-ordered snapshot.
        if (orders.isEmpty() || orders.values().stream().noneMatch(order -> order.magic != null)) return;
        for (ObjectEntry caster : world.partyMembers()) {
            Order current = order(caster);
            if (current == null || current.magic == null) continue;
            cancel(caster);
            String error = current.target == null && SpellCatalog.worldTarget(current.spell)
                    ? current.magic.castAt(current.spell, current.x, current.y, current.z)
                    : current.magic.cast(current.spell, current.target);
            if (error != null) {
                message.accept(error);
            }
        }
    }

    ObjectEntry engagedOpponent() {
        Order current = order(avatar);
        if (current == null && (avatar.npc.attackMode == CombatAI.FLEE || avatar.npc.attackMode == CombatAI.MANUAL)) return null;
        return current == null || current.target == null ? automatic : current.magic == null ? current.target : null;
    }

    private boolean steer(Order order) {
        Direction direction = movement.inputDirection();
        ObjectEntry b = world.barges.vehicle();
        if (world.scripted(b)) {
            return false;
        }
        if (order != null && order.target != null) return false;
        if (direction == null && order != null) {
            // Like Exult, aim the centre of the hull at the destination.
            int dx = order.x - (x(b) - b.bargeWidth / 2), dy = order.y - (y(b) - b.bargeHeight / 2);
            if (order.magic != null || dx == 0 && dy == 0) {
                orders.remove(avatar);
                return false;
            }
            direction = ActorMotion.direction(dx, dy);
        }
        if (direction == null) {
            return false;
        }
        if (!world.barges.steer(direction)) {
            if (order != null) {
                orders.remove(avatar);
                message.accept("The way is blocked.");
            }
            return false;
        }
        movement.syncFromScript();
        return true;
    }

    // Run at the existing player movement cadence, with bounded path searches.
    boolean stepAvatar() {
        if (paused() || world.cannotAct(avatar, false) || simulation.combat.attacking(avatar) && !world.onDeck(avatar)) {
            return false;
        }
        Order o = order(avatar);
        if (world.barges != null && world.barges.driving()) {
            return steer(o);
        }
        if (o == null && automatic != null && avatar.npc.attackMode == CombatAI.FLEE && !movement.hasInput()) {
            int d = CombatAI.distance(avatar, automatic);
            if (d >= RETREAT_DISTANCE || !enemy(avatar, automatic)) return false;
            for (Direction dir : Direction.values()) {
                int dx = x(avatar) + dir.dx - x(automatic), dy = y(avatar) + dir.dy - y(automatic);
                if (Math.max(Math.abs(dx), Math.abs(dy)) > d && movement.tryMove(dir)) return true;
            }
            return false;
        }
        if (o == null && automatic != null && avatar.npc.attackMode != CombatAI.MANUAL) {
            o = new Order(automatic, 0, 0, 0, null, -1);
        }
        if (o == null) {
            return movement.step();
        }
        if (o.magic != null) {
            return false;
        }
        ObjectEntry foe = o.target;
        if (foe != null && !enemy(avatar, foe)) {
            cancel(avatar);
            return false;
        }
        int tx = foe == null ? o.x : x(foe), ty = foe == null ? o.y : y(foe);
        int tz = foe == null ? o.z : foe.tz;
        if (foe != null && simulation.combat.inReach(map, avatar, foe)) {
            path = null;
            movement.face(tx, ty);
            return false;
        }
        if (path == null || goalX != tx || goalY != ty) {
            goalX = tx;
            goalY = ty;
            pathIndex = 0;
            path = new NpcPathfinder(map, new ActorMotion(map, avatar), tx, ty, tz,
                    foe == null ? 0 : simulation.combat.approachRange(avatar, foe));
            path.opponent = foe;
            if (foe != null) path.flankPartner = simulation.avatarFlankPartner(foe);
        }
        path.advance(NpcSimulation.PATH_SLICE);
        if (!path.done) {
            return false;
        }
        if (path.path != null && pathIndex == path.path.size()) {
            cancel(avatar);
            return movement.step();
        }
        if (path.path != null) {
            var node = path.path.get(pathIndex++);
            int dx = node.x - x(avatar), dy = node.y - y(avatar);
            if (Math.max(Math.abs(dx), Math.abs(dy)) == 1 && movement.tryMove(ActorMotion.direction(dx, dy))) {
                retries = 0;
                if (foe == null && x(avatar) == tx && y(avatar) == ty) {
                    cancel(avatar);
                }
                return true;
            }
        }
        if (path.path == null || ++retries >= 3) {
            if (automatic != null) {
                unreachable = automatic;
                retryAt = simulation.elapsedSeconds() + 3;
            } else {
                message.accept("No path to that destination.");
            }
            cancel(avatar);
        }
        path = null;
        return false;
    }

}
