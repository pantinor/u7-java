package ultima7;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;
import static ultima7.Usecode.integer;

final class UsecodeScheduler {

    Consumer<int[]> viewArea = tile -> {};
    Consumer<int[]> viewTile = tile -> {};
    Runnable displayMap = () -> {};
    java.util.function.IntConsumer wizardEye = ticks -> {};
    int telekinesisFunction = -1;
    private static final double TICK = .1;
    private static final int MAX_EVENTS = 64, MAX_COMMANDS = 256;
    private final Usecode code;
    private final byte[] flags;
    final UsecodeWorld world;
    final PartyTorch partyTorch;
    private final WorldCollision map;
    private final EggActivation eggs;
    private boolean arriving;
    private Runnable onArrival = () -> {
    };
    final MonsterSpawner creatures;
    private final ObjectEntry avatar;
    private final List<ObjectEntry> actors;
    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private final PriorityQueue<Script> scripts = new PriorityQueue<>(Comparator
            .comparingDouble((Script s) -> s.due).thenComparingLong(s -> s.order));
    private long sequence;
    private double now, nextProximity = 10;
    private int proximityIndex;
    private Script running;
    private GameMusic music;

    void setMusic(GameMusic music) {
        this.music = music;
    }

    void playMusic(int score) {
        if (music != null) {
            music.play(score & 255, (score & 256) != 0);
        }
    }

    int musicTrack() {
        return music == null ? -1 : music.track();
    }

    void endLoop(int track) {
        if (music != null) {
            music.endLoop(track);
        }
    }
    private final BiConsumer<ObjectEntry, Usecode.Session> present;
    private final Consumer<String> output;
    private BiConsumer<ObjectEntry, String> speechListener;

    private static final class Event {

        final ObjectEntry caller, caster;
        final int function, event;
        int track = -1;

        Event(ObjectEntry caller, int function, int event, ObjectEntry caster) {
            this.caller = caller;
            this.caster = caster;
            this.function = function;
            this.event = event;
        }
    }

    private final class Script {

        final ActorMotion motion;
        final List<Object> commands;
        final long order = sequence++;
        String origin = UsecodeTrace.ENABLED ? UsecodeTrace.site() : null;
        int ip;
        boolean protectedScript, cancelled, casting;
        double due;

        Script(ObjectEntry target, List<Object> commands, int ticks) {
            motion = new ActorMotion(map, target);
            this.commands = new java.util.ArrayList<>(commands);
            due = now + Math.max(1, ticks) * TICK;
            protectedScript = integer(commands.get(0)) == 0x23;
        }

        int next() {
            return integer(commands.get(ip++));
        }

        void repeat(int op) {
            int start = ip - 1;
            int offset = next(), count = next();
            if (count > 0) {
                if (count != 255) {
                    commands.set(start + 2, count - 1);
                }
                ip = Math.max(0, start + offset);
            } else if (op == 0x0c) {
                commands.set(start + 2, next());
            }
        }

        void run() {
            ObjectEntry target = motion.actor;
            due = now + TICK;
            for (int budget = MAX_COMMANDS; budget > 0 && ip < commands.size(); budget--) {
                int index = ip;
                int op = next();
                boolean immediate;
                try {
                    immediate = execute(target, op);
                } catch (RuntimeException ex) {
                    if (UsecodeTrace.ENABLED) UsecodeTrace.command(origin, target, index, op, "error");
                    throw ex;
                }
                if (UsecodeTrace.ENABLED) {
                    UsecodeTrace.command(origin, target, index, op, cancelled ? "cancelled"
                            : ip <= index ? "repeat" : ip == commands.size() ? "done" : immediate ? "continue" : "yield");
                }
                if (cancelled || !immediate && (ip >= commands.size() || integer(commands.get(ip)) != 1)) return;
            }
        }

        private boolean execute(ObjectEntry target, int op) {
            switch (op) {
                case 0x01:
                    return true; // Continue in the same tick.
                case 0x00:
                case 0x02:
                case 0x21:
                    break;
                case 0x0a:
                    ip = 0;
                    break;
                case 0x0b:
                case 0x0c:
                    repeat(op);
                    return true;
                case 0x23:
                    protectedScript = true;
                    return true;
                case 0x24:
                case 0x2b:
                    boolean near = distance(target) <= next();
                    if (near == (op == 0x24)) {
                        ip -= 2;
                    }
                    break;
                case 0x27:
                case 0x28:
                case 0x29:
                    double unit = op == 0x27 ? TICK : NpcSimulation.GAME_MINUTE_SECONDS * (op == 0x29 ? 60 : 1);
                    due = now + Math.max(1, next()) * unit;
                    break;
                case 0x2c:
                    return true; // Finish-on-removal marker.
                case 0x2d:
                    if (target.npc == null || target.npc.generated()) {
                        world.remove(target);
                    }
                    cancelled = true;
                    return false;
                case 0x38:
                case 0x39:
                    int height = target.tz + (op == 0x38 ? -1 : 1);
                    if (target.shapeIndex == Shapes.BARGE) {
                        world.barges.move(target, 0, 0, Math.max(0, Math.min(10, height)), false);
                    } else {
                        motion.move(x(target), y(target), Math.max(0, Math.min(15, height)));
                    }
                    break;
                case 0x46:
                    int frame = next();
                    if (!casting || !world.onDeck(target)) {
                        motion.frame(frame);
                    }
                    break;
                case 0x48:
                    if (target.egg != null) {
                        eggs.activate(target);
                    }
                    break;
                case 0x4d:
                case 0x4e:
                case 0x4f:
                case 0x50:
                    int count = map.record(target.shapeIndex).frames.length;
                    if (count > 0) {
                        int index = target.frameIndex + (op <= 0x4e ? 1 : -1);
                        motion.frame(op == 0x4e || op == 0x50 ? Math.floorMod(index, count)
                                : Math.max(0, Math.min(count - 1, index)));
                    }
                    break;
                case 0x52:
                    say(target, String.valueOf(commands.get(ip++)));
                    break;
                case 0x53:
                    int dir = next();
                    step(motion, dir, next());
                    break;
                case 0x54:
                    int song = next();
                    if (song >= 0 && song <= 255 && ip < commands.size()) {
                        int loop = integer(commands.get(ip));
                        if (loop == 0 || loop == 1) {
                            song |= next() << 8;
                        }
                    }
                    playMusic(song);
                    break;
                case 0x56:
                    speech(next());
                    break;
                case 0x58:
                    world.playSound(next());
                    break;
                case 0x78: {
                    int amount = next(), type = next();
                    if (world.scriptedCombat() != null) {
                        world.scriptedCombat().damage(target, 0, amount, type, false);
                    }
                    break;
                }
                case 0x7a:
                    if (world.scriptedCombat() != null) {
                        world.scriptedCombat().release(target);
                    }
                    break;
                case 0x5a:
                    int weather = next() & 255;
                    if (weather == 255 || world.weather.type() != 0) {
                        world.weather.set(weather == 255 ? 0 : weather, 15, world.gameMinutes(), null);
                    }
                    break;
                case 0x55:
                    int function = next();
                    if (function >= 0 && function < 256 && ip < commands.size() && commands.get(ip).equals(0)) ip++;
                    enqueue(target, function, target.egg == null ? Usecode.INTERNAL : Usecode.EGG_PROXIMITY);
                    break;
                case 0x59:
                    int facing = PlayerMovement.standingFrame(direction(next()));
                    if (!casting || !world.onDeck(target)) {
                        motion.frame(facing);
                    }
                    break;
                case 0x80:
                    enqueue(target, next(), next());
                    break;
                case 0x81:
                    world.resurrect(target);
                    break;
                default:
                    if (op >= 0x30 && op <= 0x37) {
                        step(motion, op, 0);
                    } else if (op >= 0x61 && op <= 0x70) {
                        if (!casting || !world.onDeck(target)) {
                            motion.frame((target.frameIndex & 48) + op - 0x61);
                        }
                    } else {
                        throw new IllegalArgumentException(String.format("Unsupported script command %02X", op));
                    }
            }
            return false;
        }
    }

    UsecodeScheduler(Usecode code, byte[] flags, UsecodeWorld world, WorldCollision map,
            BiConsumer<ObjectEntry, Usecode.Session> present, Consumer<String> output) {
        this.code = code;
        this.flags = flags;
        this.world = world;
        this.map = map;
        this.present = present;
        this.output = output;
        avatar = world.actor(-356);
        actors = world.actors();
        creatures = world.encounters(map);
        eggs = new EggActivation(map, this, creatures);
        map.onDeparture(eggs::checkItemTriggers);
        map.onPlacement(item -> {
            world.registerPlaced(item);
            eggs.checkItemTriggers(item, -1, -1, -1);
        });
        partyTorch = new PartyTorch(world, this);
        world.bindScripts(this, map);
        // Black Gate starts with the Avatar hidden until the arrival sequence reveals them.
        if (avatar != null && flags.length > 0x3b && flags[0x3b] == 0) {
            world.setFlag(avatar, 16, true);
        }
    }

    private static Direction direction(int value) {
        for (Direction d : Direction.values()) {
            if (d.compassIndex == (value & 7)) {
                return d;
            }
        }
        throw new IllegalStateException();
    }

    private void step(ActorMotion motion, int dir, int dz) {
        ObjectEntry target = motion.actor;
        Direction d = direction(dir);
        int z = target.tz + dz;
        if (target.currentChunk == null || z < 0 || z > 15) {
            return;
        }
        if (target.shapeIndex == Shapes.BARGE) {
            // One scripted ferry step spans four tiles.
            for (int i = 0; i < 4; i++) {
                if (!world.barges.move(target, dir < 0 ? 0 : d.dx, dir < 0 ? 0 : d.dy, z, true)) {
                    break;
                }
            }
        } else if (dir < 0) {
            motion.move(x(target), y(target), z);
        } else {
            motion.step(x(target) + d.dx, y(target) + d.dy, z);
        }
    }

    void refreshFrame(ObjectEntry item) {
        ShapeRecord shape = map.record(item.shapeIndex);
        if (shape != null) {
            item.flat = shape.get3dHeight() == 0;
            new ActorMotion(map, item).frame(item.frameIndex);
        }
    }

    boolean hasRoom(ObjectEntry ignore, int shape, int frame, int x, int y, int z) {
        ShapeRecord record = map.record(shape);
        if (record == null || z < 0 || z > WorldCollision.MAX_LIFT) {
            return false;
        }
        for (int ty = y; ty > y - record.get3dYtiles(frame); ty--) {
            for (int tx = x; tx > x - record.get3dXtiles(frame); tx--) {
                if (tx < 0 || ty < 0 || !map.clearOfObjects(tx, ty, z, Math.max(1, record.get3dHeight()), ignore)
                        || map.findWalkingLift(tx, ty, z, 1, ignore) != z) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean place(ObjectEntry item, int tx, int ty, int lift) {
        if (!placeSpawn(item, tx, ty, lift)) {
            return false;
        }
        map.itemPlaced(item);
        return true;
    }

    // Egg creation itself must not set off another placement trigger.
    boolean placeSpawn(ObjectEntry item, int tx, int ty, int lift) {
        if (item.npc != null || lift < 0 || lift > 15 || tx < 0 || ty < 0 || map.chunkAt(tx / 16, ty / 16) == null) {
            return false;
        }
        ShapeRecord record = map.record(item.shapeIndex);
        if (record == null || record.frames == null || record.frames.length == 0) {
            return false;
        }
        ActorMotion motion = new ActorMotion(map, item);
        if (!motion.frame(item.frameIndex)) {
            return false;
        }
        Inventory.detach(item);
        item.flat = record.get3dHeight() == 0;
        return motion.move(tx, ty, lift);
    }

    void onSpeech(BiConsumer<ObjectEntry, String> listener) {
        speechListener = listener;
    }

    void say(ObjectEntry target, String text) {
        if (target.npc != null && target.npc.generated()) {
            ShapeRecord shape = map.record(target.shapeIndex);
            if (shape != null && shape.monster != null && shape.monster.silent) return;
        }
        String speech = Usecode.cleanText(text);
        if (!speech.isEmpty()) {
            if (speechListener != null) {
                speechListener.accept(target, speech);
            } else {
                output.accept(target.npc == null ? speech : UsecodeWorld.name(target) + ": " + speech);
            }
        }
    }

    static boolean isWallControl(ObjectEntry item) {
        return item != null && (item.shapeIndex == 787 || item.shapeIndex == 788);
    }

    boolean activateWallControl(ObjectEntry item) {
        if (!isWallControl(item) || !map.canReachControl(world.actor(-356), item)) {
            return false;
        }
        // Black Gate's double-click handler requests event 7 after walking into reach.
        enqueue(item, functionFor(item), 7);
        return true;
    }

    int functionFor(ObjectEntry caller) {
        return caller.npc != null && caller.npc.usecode >= 0 ? caller.npc.usecode : caller.shapeIndex;
    }

    boolean hasItemScript(ObjectEntry item) {
        return item != null && item.npc == null && item.egg == null && code.hasFunction(functionFor(item));
    }

    boolean hasSpell(int spell) {
        return code.hasFunction(SpellCatalog.BASE + spell);
    }

    String incantation(int spell) {
        return code.incantation(spell);
    }

    boolean spellSight(ObjectEntry caster, ObjectEntry target) {
        return map.canSeeActor(caster, target, SpellCatalog.COMBAT_RANGE);
    }

    // Some original BG routines explicitly pass -356 for the caster. Only redirect
    // caster-specific queries. Party lists and story references still need the Avatar.
    private Object spellIntrinsic(int spell, ObjectEntry caster, int id, Object[] args, Object caller) {
        if (caster != null && caster != avatar && args.length > 0 && integer(args[0]) == -356) {
            if (id == Intrinsic.DIRECTION_FROM.id
                    || id == Intrinsic.GET_OBJECT_POSITION.id && (spell == SpellCatalog.LOCATE || spell == SpellCatalog.REVEAL)
                    || id == Intrinsic.GET_NPC_OBJECT.id && (spell == SpellCatalog.CONJURE || spell == SpellCatalog.DETECT_TRAP)
                    || id == Intrinsic.GET_NPC_PROP.id && spell == SpellCatalog.DEATH_BOLT) {
                args[0] = caster;
            }
        }
        return world.intrinsic(id, args, caller);
    }

    String castSpell(int spell, ObjectEntry caster, ObjectEntry target, boolean automatic, List<Object> tile) {
        // Death Bolt treats a non-Avatar weapon event as a hit on the caller.
        int event = automatic && caster == avatar && SpellCatalog.weaponEvent(spell)
                ? Usecode.WEAPON : Usecode.DOUBLE_CLICK;
        Usecode.Session session = code.start(SpellCatalog.BASE + spell, caster, event, flags, (id, args, caller) -> {
            if (id == Intrinsic.CLICK_ON_ITEM.id && tile != null) return tile;
            if (id == Intrinsic.CLICK_ON_ITEM.id && target != null) {
                return List.of(target, x(target), y(target), target.tz);
            }
            if (id == Intrinsic.EXECUTE_USECODE_ARRAY.id && world.actor(args[0]) == caster) {
                // The casting sequence ends in a gesture. Restore the standing pose
                // and hold movement until the callback has run.
                List<Object> commands = new java.util.ArrayList<>(Usecode.list(args[1]));
                commands.add(0x61);
                Script gesture = new Script(caster, commands, 1);
                gesture.casting = true;
                scripts.add(gesture);
                return 1;
            }
            return spellIntrinsic(spell, caster, id, args, caller);
        });
        if (session.waiting() == Usecode.Wait.ERROR) {
            return session.error();
        }
        return session.waiting() == Usecode.Wait.DONE ? null : "Unexpected spell prompt.";
    }

    String useTorch(Inventory source, ObjectEntry torch) {
        if (!Inventory.isTorch(torch)) {
            return "That is not a torch.";
        }
        if (torch.owner == null) {
            if (!map.canReach(avatar, torch)) {
                return "Move closer to the torch.";
            }
        } else if (!source.carried(torch)) {
            return "That torch is inaccessible.";
        }
        if (torch.shapeIndex == Inventory.TORCH) {
            if (torch.quality == 255) {
                return "That torch is spent.";
            }
            if (torch.owner != null) {
                String error = source.readyTorch(torch);
                if (error != null) {
                    return error;
                }
            }
        }
        Usecode.Session session = interact(torch);
        if (session == null) {
            return "Torch script unavailable.";
        }
        if (session.waiting() == Usecode.Wait.ERROR) {
            return session.error();
        }
        return torch.shapeIndex == Inventory.LIT_TORCH ? "Torch lit." : "Torch extinguished.";
    }

    // These drops supply the target to the original item script. Other drops still
    // go through normal placement, inventory and collision checks.
    String useOnDrop(ObjectEntry item, ObjectEntry target) {
        if (target == null) return null;
        boolean cage = item.shapeIndex == Shapes.SOUL_CAGE;
        boolean well = cage && target.shapeIndex == Shapes.WELL_OF_SOULS;
        boolean horance = target.npc != null && target.npc.id == 141;
        boolean potion = item.shapeIndex == Shapes.VIAL && item.frameIndex == 5
                && (horance || target.shapeIndex == Shapes.SOUL_CAGE);
        if (!well && !(cage && horance) && !potion) return null;
        if (!map.canReach(avatar, target)) return "Move closer to the target.";
        if (well && item.frameIndex == 0) return "The Soul Cage is already charged.";
        if (cage && item.frameIndex > 1) return "The Soul Cage is unfinished.";
        if (cage && horance && item.frameIndex != 0) return "Charge the cage at the Well of Souls first.";

        Usecode.Session session = interact(item);
        if (session == null) return "Item script unavailable.";
        session.selectTarget(ItemInteraction.target(target));
        if (session.waiting() == Usecode.Wait.ERROR) return session.error();
        if (well) return item.frameIndex == 0 ? "The Soul Cage glows with power." : "The Soul Cage did not charge.";
        if (potion) return item.owner == null && item.currentChunk == null
                ? "The mixture takes effect." : "Trap Horance in the Soul Cage first.";
        return flags[431] != 0 ? "Horance is trapped in the Soul Cage." : "Wait until Horance is asleep in his bed.";
    }

    Usecode.Session interact(ObjectEntry caller) {
        return interact(caller, world);
    }

    Usecode.Session interact(ObjectEntry caller, Usecode.World context) {
        int function = functionFor(caller);
        return code.hasFunction(function) ? code.start(function, caller, flags, context) : null;
    }

    // This callback needs the dragon's location and inventory before the body is created.
    void dragonDeath(ObjectEntry actor) {
        if (!code.hasFunction(504)) return;
        Usecode.Session session = code.start(504, actor, Usecode.INTERNAL, flags, world);
        if (session.waiting() == Usecode.Wait.ERROR) output.accept(session.error());
        else if (session.waiting() != Usecode.Wait.DONE) present.accept(actor, session);
    }

    void equipmentChanged(ObjectEntry item, boolean ready) {
        // Invisibility and protection are derived from slots. Regeneration is a timed script.
        if (item.shapeIndex != 298 || !code.hasFunction(298)) return;
        Usecode.Session session = code.start(298, item, ready ? 5 : 6, flags, world);
        if (session.error() != null) output.accept(session.error());
    }

    void speech(int track) {
        if (code.hasFunction(0x614)) {
            Event line = new Event(avatar, 0x614, Usecode.INTERNAL, null);
            line.track = track;
            events.add(line);
        }
    }

    boolean beginDeath() {
        if (!code.hasFunction(0x60e)) return false;
        if (!world.recovering) {
            world.recovering = true;
            events.addFirst(new Event(avatar, 0x60e, Usecode.WEAPON, null));
        }
        return true;
    }

    boolean enqueue(ObjectEntry caller, int function, int event) {
        return enqueue(caller, function, event, null);
    }

    boolean eggPending(ObjectEntry egg) {
        return events.stream().anyMatch(e -> e.caller == egg && e.event == Usecode.EGG_PROXIMITY);
    }

    boolean enqueue(ObjectEntry caller, int function, int event, ObjectEntry caster) {
        if (caller != null && code.hasFunction(function)) {
            events.add(new Event(caller, function, event, caster));
            return true;
        } else if (caller != null && event == Usecode.EGG_PROXIMITY) {
            output.accept(String.format("Missing egg function %04X", function));
        }
        return false;
    }

    boolean schedule(ObjectEntry target, List<Object> commands, int ticks) {
        if (target == null || commands.isEmpty()) {
            return false;
        }
        // BG telekenesis marks the next matching usecode call as a double click.
        // Bind it to the task now so Great Ignite can queue many lights at once.
        if (telekinesisFunction >= 0) {
            int i = commands.get(0).equals(0x23) ? 1 : 0;
            if (commands.size() == i + 2 && integer(commands.get(i)) == 0x55
                    && integer(commands.get(i + 1)) == telekinesisFunction) {
                commands = new java.util.ArrayList<>(commands);
                commands.set(i, 0x80);
                commands.add(Usecode.DOUBLE_CLICK);
                telekinesisFunction = -1;
            }
        }
        Script script = new Script(target, commands, ticks);
        if (!script.protectedScript) {
            halt(target);
        }
        scripts.add(script);
        return true;
    }

    void registerCreature(ObjectEntry creature) {
        actors.add(creature);
    }

    void unregisterCreature(ObjectEntry creature) {
        creatures.forget(creature);
        eggs.forget(creature);
        actors.removeIf(actor -> actor == creature);
    }

    void forgetObject(ObjectEntry object) {
        if (world.scriptedCombat() != null) {
            world.scriptedCombat().cancel(object);
        }
        events.removeIf(event -> event.caller == object || event.caster == object);
        scripts.removeIf(script -> script.motion.actor == object);
        if (running != null && running.motion.actor == object) {
            running.cancelled = true;
        }
    }

    void halt(ObjectEntry target) {
        // A torch's first fuel tick is protected against interruption by movement.
        // Explicitly extinguishing it must still cancel that tick.
        scripts.removeIf(s -> s.motion.actor == target && (!s.protectedScript || Inventory.isTorch(target)));
        if (world.scriptedCombat() != null && scripts.stream().noneMatch(s -> s.motion.actor == target)) {
            world.scriptedCombat().cancel(target);
        }
        if (running != null && running.motion.actor == target && !running.protectedScript) {
            running.cancelled = true;
        }
    }

    boolean casting(ObjectEntry actor) {
        for (Script script : scripts) {
            if (script.motion.actor == actor && script.casting) {
                return true;
            }
        }
        return false;
    }

    boolean scheduled(ObjectEntry item) {
        return scripts.stream().anyMatch(script -> script.motion.actor == item);
    }

    boolean inside() {
        if (avatar == null || avatar.currentChunk == null) {
            return false;
        }
        int roof = map.lowestBlockedLift(x(avatar), y(avatar), avatar.tz + 4);
        return roof >= 0 && roof < 31;
    }

    boolean water(List<Object> pos) {
        if (pos.size() < 2 || pos.size() > 4) {
            return false;
        }
        int offset = pos.size() == 4 ? 1 : 0;
        ObjectEntry item = offset == 1 ? world.actor(pos.get(0)) : null;
        if (item != null) {
            ShapeRecord shape = map.record(item.shapeIndex);
            return shape != null && shape.isWater();
        }
        int tx = integer(pos.get(offset)), ty = integer(pos.get(offset + 1));
        if (tx < 0 || ty < 0) {
            return false;
        }
        var chunk = map.chunkAt(tx / 16, ty / 16);
        if (chunk == null || chunk.shapes == null) {
            return false;
        }
        var tile = chunk.shapes[ty % 16][tx % 16];
        ShapeRecord shape = tile == null ? null : map.record(tile.shapeIndex);
        return shape != null && shape.isWater();
    }

    boolean controls(ObjectEntry actor) {
        for (Script script : scripts) {
            if (script.motion.actor == actor && (script.casting || !script.protectedScript)) {
                return true;
            }
        }
        return false;
    }

    private int distance(ObjectEntry target) {
        return Math.max(Math.abs(x(target) - x(avatar)), Math.abs(y(target) - y(avatar)));
    }

    void weatherEgg(ObjectEntry egg) {
        int data = egg.egg.data1;
        world.weather.set(data & 255, (data >>> 8) & 255, world.gameMinutes(), egg);
    }

    void onTeleport(Runnable listener) {
        onArrival = listener;
    }

    boolean guardsAvailable() {
        if (avatar == null || avatar.currentChunk == null || (flags.length > 30 && flags[30] != 0)) {
            return false;
        }
        int tx = x(avatar), ty = y(avatar);
        return GuardDistrict.guarded(tx, ty) && new WorldVisibility(map).dungeonLiftAt(tx, ty) <= avatar.tz;
    }

    boolean teleportParty(int tx, int ty, int lift) {
        return !arriving && relocate(avatar, tx, ty, lift, true);
    }

    boolean relocate(ObjectEntry actor, int tx, int ty, int lift, boolean party) {
        if (actor == null || actor.npc == null || world.isDead(actor) || lift < 0 || lift > 15
                || tx < 0 || ty < 0 || map.chunkAt(tx / 16, ty / 16) == null) {
            return false;
        }
        world.beforeRelocation(actor, tx, ty, lift);
        ActorMotion motion = new ActorMotion(map, actor);
        if (!motion.move(tx, ty, lift)) {
            return false;
        }
        if (actor != avatar) {
            actor.hidden = false; // Reintroduce a living NPC after remove_npc.
        }
        motion.stand();
        if (actor == avatar) {
            arriving = true;
            if (party) {
                world.partyArrived();
            }
            onArrival.run();
        }
        return true;
    }

    private void checkEggs(int hour, boolean landing) {
        if (!landing && world.barges.driving()) {
            eggs.update(world.barges.vehicle(), true, hour, false);
            return;
        }
        eggs.update(avatar, true, hour, landing);
        for (int i = 0; i < actors.size() && (landing || !arriving); i++) {
            ObjectEntry actor = actors.get(i);
            if (actor != avatar && world.isParty(actor) && actor.currentChunk != null && !world.isDead(actor)) {
                eggs.update(actor, false, hour, landing);
            }
        }
    }

    void update(double seconds, int hour) {
        now = seconds;
        if (avatar == null || avatar.currentChunk == null) {
            return;
        }
        if (!world.recovering) updateWorld(hour);
        runDue();
        partyTorch.update();
    }

    private void updateWorld(int hour) {
        world.barges.update();
        eggs.tick(now, hour, avatar);
        if (!arriving) {
            checkEggs(hour, false);
        }
        if (arriving) {
            checkEggs(hour, true);
            arriving = false;
        }
        if (world.stoppedSeconds <= 0 && now >= nextProximity) {
            nextProximity = now + 5;
            for (int n = 0; n < actors.size(); n++) {
                ObjectEntry actor = actors.get(proximityIndex++ % actors.size());
                if (actor != avatar && !actor.hidden && actor.currentChunk != null && distance(actor) <= 8
                        && !world.cannotAct(actor, false) && !controls(actor) && code.hasFunction(functionFor(actor))) {
                    enqueue(actor, functionFor(actor), Usecode.NPC_PROXIMITY);
                    break;
                }
            }
        }
    }

    private void runDue() {
        for (int budget = MAX_EVENTS; budget > 0; budget--) {
            if (!events.isEmpty()) {
                Event e = events.remove();
                if (e.track >= 0) world.startSpeech(e.track);
                // Weapon callbacks receive the struck object without prompting the player again.
                int spell = e.function - SpellCatalog.BASE;
                Usecode.World context = world;
                if (e.event == Usecode.WEAPON) {
                    context = (id, args, caller) -> id == Intrinsic.CLICK_ON_ITEM.id ? ItemInteraction.target(e.caller)
                            : spellIntrinsic(spell, e.caster, id, args, caller);
                } else if (e.event == Usecode.INTERNAL && (spell == SpellCatalog.LOCATE || spell == SpellCatalog.CONJURE)) {
                    context = (id, args, caller) -> spellIntrinsic(spell, e.caller, id, args, caller);
                }
                boolean burning = e.caller.shapeIndex == Inventory.LIT_TORCH;
                // Fire Ring and Delayed Blast only implement the cast branch for event 1.
                boolean areaWeapon = e.event == Usecode.WEAPON && (spell == SpellCatalog.FIRE_RING
                        || spell == SpellCatalog.DELAYED_BLAST || spell == SpellCatalog.EXPLOSION);
                int event = areaWeapon && spell != SpellCatalog.EXPLOSION ? Usecode.DOUBLE_CLICK : e.event;
                ObjectEntry caller = areaWeapon && e.caster != null ? e.caster : e.caller;
                Usecode.Session session = code.start(e.function, caller, event, flags, context);
                if (e.function == 0x60e && (e.event == Usecode.INTERNAL || session.waiting() == Usecode.Wait.ERROR)) {
                    world.recovering = false;
                }
                if (world.outcome != null) return;
                if (burning && e.caller.shapeIndex == Inventory.TORCH && e.caller.quality == 255) {
                    String message = partyTorch.burnedOut(e.caller, map);
                    if (message != null) {
                        output.accept(message);
                    }
                }
                if (session.mapRequested()) {
                    displayMap.run();
                    return;
                }
                if (session.waiting() == Usecode.Wait.ERROR) {
                    output.accept(session.error());
                } else if (session.waiting() != Usecode.Wait.DONE) {
                    present.accept(e.caller, session);
                    return;
                }
            } else if (!scripts.isEmpty() && scripts.peek().due <= now) {
                running = scripts.remove();
                try {
                    running.run();
                    if (!running.cancelled && running.ip < running.commands.size()) {
                        scripts.add(running);
                    }
                } catch (RuntimeException ex) {
                    output.accept("Script failed: " + ex.getMessage());
                } finally {
                    running = null;
                }
            } else {
                break;
            }
        }
    }

    void capture(SaveGame.Scripts saved, java.util.BitSet visited) {
        partyTorch.capture(saved, visited);
        saved.nextProximity = nextProximity;
        saved.cursor = proximityIndex;
        eggs.capture(saved, visited);
        for (Event e : events) {
            if (!visited.get(e.caller.objectId) || (e.caster != null && !visited.get(e.caster.objectId))) continue;
            saved.events.add(new int[]{SaveGame.id(e.caller, visited), e.function, e.event, SaveGame.id(e.caster, visited), e.track});
        }
        scripts.stream().sorted(Comparator.comparingLong(s -> s.order)).forEach(s -> {
            if (!visited.get(s.motion.actor.objectId)) return;
            SaveGame.Task task = new SaveGame.Task();
            task.target = SaveGame.id(s.motion.actor, visited);
            if (UsecodeTrace.ENABLED) task.origin = s.origin;
            task.ip = s.ip;
            task.due = s.due;
            task.protectedScript = s.protectedScript;
            task.commands = SaveGame.Value.of(s.commands, visited);
            if (task.commands != null) saved.tasks.add(task);
        });
    }

    void restore(SaveGame save, ObjectEntry[] objects) {
        partyTorch.restore(save);
        now = save.world.seconds + save.world.scriptOffset;
        nextProximity = save.scripts.nextProximity;
        proximityIndex = save.scripts.cursor;
        SaveGame.require(proximityIndex >= 0 && Double.isFinite(nextProximity), "Invalid proximity event");
        eggs.restore(save, objects, avatar);
        for (int[] e : save.scripts.events) {
            SaveGame.require(e[0] != 0 && code.hasFunction(e[1]), "Invalid queued event");
            enqueue(save.object(e[0]), e[1], e[2], e.length > 3 ? save.object(e[3]) : null);
            if (e.length > 4) events.getLast().track = e[4];
        }
        for (SaveGame.Task task : save.scripts.tasks) {
            List<Object> commands = Usecode.list(task.commands.resolve(save));
            SaveGame.require(task.target != 0 && task.ip >= 0 && task.ip < commands.size()
                    && Double.isFinite(task.due), "Invalid queued script");
            Script script = new Script(save.object(task.target), commands, 1);
            script.origin = task.origin;
            script.ip = task.ip;
            script.due = task.due;
            script.protectedScript = task.protectedScript;
            scripts.add(script);
        }
    }

}
