package ultima7;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes.ShapeClass;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;
import static ultima7.Usecode.*;

final class UsecodeWorld implements Usecode.World {

    private final Map<Integer, ObjectEntry> actors = new HashMap<>();
    private final Map<ObjectEntry, Long> flags = new IdentityHashMap<>();
    private final Map<ObjectEntry, int[]> properties = new IdentityHashMap<>();
    private final Map<ObjectEntry, Integer> schedules = new IdentityHashMap<>();
    private final Map<ObjectEntry, Integer> alignments = new IdentityHashMap<>();
    private final Map<ObjectEntry, ObjectEntry> oppressors = new IdentityHashMap<>();
    private final Map<Integer, Long> timers = new HashMap<>();
    private final Random random = new Random();
    final StatusEffects effects = new StatusEffects(this, random);
    private final long started = System.currentTimeMillis();
    private final List<ObjectEntry> objects = new ArrayList<>();
    java.util.function.BiConsumer<ObjectEntry, Object[]> spriteEffect = (anchor, args) -> {
    };
    private final ObjectEntry avatar;
    private final Inventory inventory;
    private ObjectEntry lastCreated;
    private NpcSimulation simulation;
    final WorldWeather weather = new WorldWeather();
    private UsecodeScheduler scripts;

    enum Outcome {
        SAVED, LEFT, RESTART
    }
    Outcome outcome;
    int speechTrack = -1;
    java.util.function.IntConsumer voice = track -> {
    };

    void startSpeech(int track) {
        speechTrack = track;
        voice.accept(track);
    }
    boolean recovering;
    double stoppedSeconds, scriptOffset;
    ObjectEntry cameraActor;
    BargeSystem barges;

    interface Gumps {

        boolean open();

        void close(ObjectEntry item);

        void say(ObjectEntry item, String text);
    }

    Gumps gumps;

    boolean onDeck(ObjectEntry actor) {
        return barges != null && (actor == avatar || isParty(actor)) && barges.sailing() && barges.moving(actor);
    }

    boolean avatarLeftSeat() {
        return simulation != null && simulation.scheduleType(avatar) != NpcSimulation.SIT;
    }

    void cancelSteering() {
        if (simulation != null && simulation.controls != null) {
            simulation.controls.cancel(avatar);
        }
    }

    void beforeRelocation(ObjectEntry actor, int x, int y, int lift) {
        if (simulation != null) {
            simulation.beforeRelocation(actor, x, y, lift);
        }
    }

    private void armageddon() {
        for (ObjectEntry victim : new ArrayList<>(actors.values())) {
            int shape = victim.shapeIndex;
            if (victim == avatar || isDead(victim) || shape == 403 || shape == 482 || shape == 466
                    || victim.npc.generated() && (victim.currentChunk == null || CombatAI.distance(avatar, victim) > 40)) {
                continue;
            }
            if (scripts != null) {
                scripts.halt(victim);
            }
            effects.clear(victim);
            int[] stats = properties.get(victim);
            stats[3] = -stats[0] / 3 - 1;
            victim.defeated = true;
            writeFlag(victim, 4, true);
            if (simulation != null) {
                simulation.knockDown(victim);
            }
        }
    }

    private boolean moveObject(Object ref, ObjectEntry object, List<Object> pos) {
        if (scripts == null || pos.size() < 2) {
            return false;
        }
        int tx = integer(pos.get(0)), ty = integer(pos.get(1));
        int lift = pos.size() > 2 ? integer(pos.get(2)) : 0;
        if (integer(ref) == -357) {
            return scripts.relocate(avatar, tx, ty, lift, true);
        }
        if (object == null) {
            return false;
        }
        if (object.npc != null) {
            return scripts.relocate(object, tx, ty, lift, false);
        }
        if (object.shapeIndex == Shapes.BARGE) {
            return barges.move(object, tx - x(object), ty - y(object), lift, true);
        }
        return scripts.place(object, tx, ty, lift);
    }

    void registerPlaced(ObjectEntry object) {
        if (objects.stream().noneMatch(existing -> existing == object)) {
            objects.add(object);
        }
    }
    private java.util.function.Consumer<String> progress = text -> {
    };

    void onProgress(java.util.function.Consumer<String> listener) {
        progress = listener;
    }

    private void awardExperience(ObjectEntry actor, int amount) {
        int[] stats = properties.get(actor);
        if (stats == null) {
            return;
        }
        int oldLevel = Progression.level(stats[Progression.EXPERIENCE]);
        int oldTraining = stats[Progression.TRAINING];
        int gained = Progression.award(stats, amount);
        if (gained == 0 || actor != avatar && !isParty(actor)) {
            return;
        }
        String who = actor == avatar ? "Avatar" : name(actor);
        int level = Progression.level(stats[Progression.EXPERIENCE]);
        String notice = who + " gained " + gained + " XP.";
        if (level > oldLevel) {
            notice += " Reached level " + level + "!";
            int points = stats[Progression.TRAINING] - oldTraining;
            if (points > 0) {
                notice += " +" + points + " training.";
            }
        }
        progress.accept(notice);
    }

    boolean unlock(ObjectEntry target) {
        boolean chest = target.shapeIndex == 522;
        if (scripts == null || !chest && (DoorInteraction.pairedShape(target.shapeIndex) < 0
                || target.frameIndex % 4 != 2)) {
            return false;
        }
        ObjectEntry key = inventory.matchingKey(partyMembers(), target.quality);
        if (key == null) {
            return false;
        }

        Usecode.Session result = interactWithTarget(key, target);
        if (result == null || result.waiting() != Usecode.Wait.DONE) {
            return false;
        }
        if (chest ? target.shapeIndex != 800 : target.frameIndex % 4 != 0) {
            return false;
        }
        target.frame = inventory.record(target).frame(target.frameIndex);
        return true;
    }

    private Usecode.Session interactWithTarget(ObjectEntry item, ObjectEntry target) {
        return interactWithTarget(item, target, false);
    }

    private Usecode.Session interactWithTarget(ObjectEntry item, ObjectEntry target, boolean eatToFull) {
        return scripts.interact(item, (id, args, caller) -> {
            if (id == Intrinsic.CLICK_ON_ITEM.id) {
                return ItemInteraction.target(target);
            }
            if (eatToFull && id == Intrinsic.GET_NPC_PROP.id && integer(args[1]) == 9 && actor(args[0]) == target) {
                return Math.min(24, properties.get(target)[9]);
            }
            if (id == Intrinsic.GET_ITEM_FLAG.id && isFood(item) && actor(args[0]) == item && integer(args[1]) == 11
                    && item.shapeIndex == 377 && (item.quality & 8) != 0) {
                return 1;
            }
            return intrinsic(id, args, caller);
        });
    }

    static boolean isBed(ObjectEntry item) {
        return item != null && (item.shapeIndex == 696 || item.shapeIndex == 1011 || item.shapeIndex == 583);
    }

    void queue(ObjectEntry item, int function, int event) {
        scripts.enqueue(item, function, event);
    }

    void message(String text) {
        scripts.say(avatar, text);
    }

    static boolean isFood(ObjectEntry item) {
        return item != null && (item.shapeIndex == 377 || item.shapeIndex == 616);
    }

    static String hunger(int food) {
        if (food == 0) {
            return "Starving";
        }
        if (food <= 4) {
            return "Very hungry";
        }
        if (food <= 9) {
            return "Hungry";
        }
        return "Fed";
    }

    boolean magebane(ObjectEntry target) {
        int[] stats = properties.get(target);
        boolean drained = stats[5] > 0;
        stats[5] = 0;
        for (ObjectEntry item : inventory.find(List.of(target), -1, -1, -1)) {
            GameData.ShapeRecord shape = inventory.record(item);
            if (shape != null && shape.readySpell) {
                remove(item);
                writeFlag(target, 31, true);
                drained = true;
            }
        }
        return drained;
    }

    SpellCasting combatBook(ObjectEntry actor) {
        return equippedBook(actor, true);
    }

    SpellCasting equippedBook(ObjectEntry actor, boolean offensive) {
        if (scripts == null || actor != avatar && !isParty(actor) || combatAlignment(actor) != CombatAI.GOOD) {
            return null;
        }
        ObjectEntry selected = null;
        for (ObjectEntry item : actor.contents) {
            if (item.owner == actor && Inventory.inHand(item) && item.spellbook != null && (!offensive || item.spellbook.combatSpell() >= 0)) {
                selected = item;
                if (item.inventorySlot == Equipment.Slot.HAND.id) {
                    break;
                }
            }
        }
        return selected == null ? null : new SpellCasting(inventory, this, scripts, selected);
    }

    boolean spellEnemy(ObjectEntry caster, ObjectEntry target) {
        return simulation != null && target != null && target != avatar && !isParty(target)
                && simulation.validOpponent(caster, target);
    }

    void spendMana(ObjectEntry caster, int cost) {
        int[] stats = properties.get(caster);
        if (cost < 0 || cost > stats[5]) {
            throw new IllegalArgumentException("Invalid mana cost");
        }
        stats[5] -= cost;
    }

    void recoverHourly() {
        for (ObjectEntry actor : actors.values()) {
            if (isDead(actor) || (rawFlags(actor) & (1L << StatusEffects.POISON)) != 0) {
                continue;
            }
            int[] stats = properties.get(actor);
            boolean hungry = (actor == avatar || isParty(actor)) && stats[9] <= 9;
            if (hungry && stats[3] > 0) {
                continue;
            }

            if (stats[3] < stats[0]) {
                int gain = !actor.npc.generated() ? 1 : Math.max(1, stats[0] >> 4);
                if (!hungry && simulation != null && simulation.scheduleType(actor) == NpcSimulation.SLEEP) {
                    gain = 1 + random.nextInt(Math.max(1, stats[0] / 3));
                }
                heal(actor, gain);
            }
            if (hungry) {
                continue;
            }
            if ((rawFlags(actor) & (1L << 31)) != 0) {
                writeFlag(actor, 31, false);
            }
            if (stats[5] < stats[6]) {
                stats[5] = Math.min(stats[6], stats[5] + 1 + random.nextInt(Math.max(1, stats[6] / 3)));
            }
        }
    }

    private void heal(ObjectEntry actor, int amount) {
        int[] stats = properties.get(actor);
        if ((isDead(actor) && !(recovering && actor == avatar)) || stats[3] >= stats[0] || amount <= 0) {
            return;
        }
        int before = stats[3];
        stats[3] += Math.min(amount, stats[0] - before);
        if (before <= 0 && stats[3] > 0) {
            setFlag(actor, 1, false);
        }
    }

    void useFood() {
        useFood(random);
    }

    void useFood(Random rolls) {
        for (ObjectEntry member : partyMembers()) {
            if (isDead(member)) {
                continue;
            }
            int[] stats = properties.get(member);
            stats[9] = Math.max(0, stats[9] - rolls.nextInt(4));
            int food = stats[9];
            if (food > 9 || scripts == null || cannotAct(member, false) || stats[3] <= 0) {
                continue;
            }

            if (rolls.nextInt(food == 0 ? 4 : food <= 4 ? 3 : 2) != 0) {
                scripts.say(member, food == 0 ? "I am starving!" : food <= 4
                        ? "I must have food!" : "I am hungry.");
            }
        }
    }

    List<ObjectEntry> partyFood() {
        List<ObjectEntry> party = partyMembers();
        List<ObjectEntry> food = inventory.find(party, 377, -1, -1);
        food.removeIf(item -> item.frameIndex == 31 || party.stream().noneMatch(owner -> owner == Inventory.outermost(item)));
        return food;
    }

    boolean canEat(ObjectEntry member) {
        return !cannotAct(member, false) && properties.get(member)[3] > 0;
    }

    int eatToFull(ObjectEntry member) {
        if (member == null || member.npc == null || member != avatar && !isParty(member) || !canEat(member)) {
            return 0;
        }
        int[] stats = properties.get(member);
        int eaten = 0;
        for (ObjectEntry item : partyFood()) {
            if (stats[9] >= 31) {
                break;
            }
            ObjectEntry source = item.owner;
            int before = stats[9];
            feed(item, member, true);
            if (item.owner != null || source.contents.stream().anyMatch(o -> o == item)) {
                stats[9] = before;
                break;
            }
            eaten++;
            if (stats[9] <= before) {
                break;
            }
        }
        return eaten;
    }

    String feed(ObjectEntry item, ObjectEntry member) {
        return feed(item, member, false);
    }

    private String feed(ObjectEntry item, ObjectEntry member, boolean eatToFull) {
        if (!isFood(item) || scripts == null || member == null || member.npc == null
                || member != avatar && !isParty(member)) {
            return "Choose a party member.";
        }
        if (!canEat(member)) {
            return name(member) + " cannot eat right now.";
        }
        if (item.owner == null && item.currentChunk == null) {
            return "That item is no longer available.";
        }
        int[] stats = properties.get(member);
        int before = stats[9];
        Usecode.Session result = interactWithTarget(item, member, eatToFull);
        if (result == null) {
            return "That cannot be eaten.";
        }
        for (int i = 0; i < 64 && result.waiting() == Usecode.Wait.TEXT; i++) {
            result.advance();
        }
        boolean consumed = item.owner == null && item.currentChunk == null;
        // Black Gate can still send a food increment after a refusal.
        if (!consumed) {
            stats[9] = before;
        }
        if (result.waiting() == Usecode.Wait.ERROR) {
            return result.error();
        }
        if (!consumed) {
            return name(member) + " declined.";
        }
        return name(member) + " - Food " + stats[9] + " / 31";
    }

    static boolean isFountain(ObjectEntry item) {
        return item != null && item.shapeIndex == 893;
    }

    String useFountain(ObjectEntry fountain, ObjectEntry target) {
        if (!isFountain(fountain) || scripts == null) {
            return "The fountain is unavailable.";
        }
        if (target == null || target.npc == null || isDead(target)) {
            return "Choose a living character.";
        }
        int health = properties.get(target)[3];
        Usecode.Session result = interactWithTarget(fountain, target);
        if (result == null) {
            return "Nothing happens.";
        }
        if (result.error() != null) {
            return result.error();
        }
        String who = target == avatar ? "The Avatar" : name(target);
        switch (fountain.quality) {
            case 1:
                return who + " falls asleep.";
            case 2:
                int restored = properties.get(target)[3] - health;
                return restored == 0 ? who + " is already at full health." : who + " recovers " + restored + " health.";
            case 3:
                return who + " is cured.";
            case 4:
                return who + " is poisoned.";
            case 5:
                return who + " awakens.";
            case 6:
                return who + " gains protection.";
            case 7:
                return "A magical light shines around you.";
            case 8:
                return who + " becomes invisible.";
            default:
                return "Nothing happens.";
        }
    }

    void bindScripts(UsecodeScheduler scripts, WorldCollision map) {
        this.scripts = scripts;
        inventory.map = map;
        for (ObjectEntry actor : actors.values()) {
            actor.equipmentChanged = scripts::equipmentChanged;
        }
        barges = new BargeSystem(this, map, objects);
    }

    void updateScripts(double seconds, int hour) {
        weather.update(gameMinutes(), avatar);
        if (scripts != null) {
            scripts.update(seconds + scriptOffset, hour);
        }
    }

    boolean casting(ObjectEntry actor) {
        return scripts != null && scripts.casting(actor);
    }

    boolean scripted(ObjectEntry actor) {
        return scripts != null && scripts.controls(actor);
    }

    void weaponHit(ObjectEntry target, int function) {
        weaponHit(null, target, function);
    }

    void weaponHit(ObjectEntry attacker, ObjectEntry target, int function) {
        if (scripts != null && function > 0 && target.currentChunk != null) {
            ObjectEntry caster = function == SpellCatalog.BASE + SpellCatalog.DEATH_BOLT && isParty(attacker) ? attacker : null;
            if (function == 0x66b || function == 0x672 || function == 0x67a) {
                caster = attacker;
            }
            scripts.enqueue(target, function, Usecode.WEAPON, caster);
        }
    }

    void trigger(ObjectEntry actor, int event) {
        if (scripts != null) {
            scripts.enqueue(actor, scripts.functionFor(actor), event);
        }
    }

    MonsterSpawner encounters(WorldCollision map) {
        return new MonsterSpawner(map, this, objects);
    }

    int nextCreatureId() {
        int id = MonsterSpawner.FIRST_ID;
        while (actors.containsKey(id)) {
            id++;
        }
        return id;
    }

    void equipCreature(ObjectEntry creature, MonsterData info, Random random) {
        info.equip(creature, inventory, random);
    }

    ObjectEntry spawnObject(ObjectEntry egg, int tx, int ty) {
        int shape = egg.egg.data2 & 1023;
        ObjectEntry item = inventory.create(shape, 0, egg.egg.data2 >>> 10);
        if (item == null || !scripts.placeSpawn(item, tx, ty, egg.tz)) {
            return null;
        }
        if (inventory.record(item).getShapeClass() == ShapeClass.QUANTITY) {
            item.quality = 1;
        }
        item.temporary = true;
        writeFlag(item, 11, true);
        objects.add(item);
        return item;
    }

    private void callGuards(boolean attack) {
        if (scripts == null || !scripts.guardsAvailable()) {
            return;
        }
        ObjectEntry nearest = null;
        for (ObjectEntry actor : actors.values()) {
            int shape = actor.shapeIndex;
            if (shape != 946 && shape != 394 && shape != 720 && shape != 806) {
                continue;
            }
            if (actor == avatar || actor.hidden || actor.currentChunk == null || isParty(actor)
                    || cannotAct(actor, false) || CombatAI.distance(actor, avatar) > 20) {
                continue;
            }
            if (attack) {
                setCreatureSide(actor, CombatAI.EVIL);
                if (simulation != null) {
                    simulation.setSchedule(actor, NpcSimulation.COMBAT);
                }
            } else if (nearest == null || CombatAI.distance(actor, avatar) < CombatAI.distance(nearest, avatar)) {
                nearest = actor;
            }
        }
        if (attack) {
            return;
        }
        if (nearest == null) {
            nearest = spawnNear(avatar, 946, CombatAI.NEUTRAL, false);
        }
        if (nearest != null) {
            scripts.enqueue(nearest, Usecode.ARREST, Usecode.DOUBLE_CLICK);
        }
    }

    void setCreatureSide(ObjectEntry creature, int alignment) {
        alignments.put(creature, alignment);
    }

    ObjectEntry spawnNear(ObjectEntry center, int shape, int side, boolean split) {
        if (scripts == null || center == null || center.currentChunk == null) {
            return null;
        }
        return scripts.creatures.spawnNear(center, shape, side, split);
    }

    private static final int[][] ORRERY_OFFSETS = {
        {2, -3, 3, -3, 1, -6, 6, -2, 7, -1, 8, 1, -4, 8, 9, -2},
        {3, -1, 4, -1, -5, -3, 3, 6, 7, 2, 4, 7, -8, 4, 8, 5},
        {3, 1, 3, 2, -3, 4, -5, 4, 2, 7, -2, 8, -9, 1, 2, 9},
        {1, 3, 1, 4, 4, 3, -5, -3, -4, 6, -7, 4, -9, -1, -4, 9},
        {-2, 3, -2, 4, 5, -2, 5, -4, -7, 2, -8, 1, -8, -4, -8, 6},
        {-4, 1, -5, 1, -5, -3, 6, 3, -7, -2, -7, -4, -7, -6, -10, 1},
        {-4, 9, -5, -1, -3, 4, -3, 6, -6, -4, -5, -6, -7, -6, -10, -2},
        {-4, 2, -4, -3, 4, 3, -6, 1, -5, -5, -3, -7, -4, -8, -8, -6},
        {-3, -3, -3, -4, 5, -2, -3, -5, -1, -7, 0, -8, -1, -9, -5, -9},
        {0, -4, 0, -5, 1, -6, 1, -6, 1, -7, 1, -8, 1, -9, -1, -10},};

    private void setOrrery(List<Object> position, int state) {
        if (scripts == null || position.size() < 3 || state < 0 || state >= ORRERY_OFFSETS.length) {
            return;
        }
        int tx = integer(position.get(0)), ty = integer(position.get(1)), lift = integer(position.get(2));
        ObjectEntry britannia = null;
        int closest = Integer.MAX_VALUE;
        for (Object item : nearby(null, tx, ty, 765, 24, 0, -359, -359)) {
            ObjectEntry globe = (ObjectEntry) item;
            int distance = Math.max(Math.abs(x(globe) - tx), Math.abs(y(globe) - ty));
            if (distance < closest) {
                britannia = globe;
                closest = distance;
            }
        }
        if (britannia == null) {
            return;
        }
        for (Object item : nearby(britannia, 988, 24, 0)) {
            ObjectEntry planet = (ObjectEntry) item;
            if (planet.frameIndex <= 7) {
                remove(planet);
            }
        }
        int[] offsets = ORRERY_OFFSETS[state];
        for (int frame = 0; frame < 8; frame++) {
            ObjectEntry planet = inventory.create(988, 0, frame);
            if (planet != null && scripts.placeSpawn(planet, tx + offsets[2 * frame], ty + offsets[2 * frame + 1], lift)) {
                objects.add(planet);
            }
        }
    }

    void temporaryEffect(int shape, int frame, int x, int y, int z, int ticks) {
        if (scripts == null) {
            return;
        }
        ObjectEntry effect = inventory.create(shape, 0, frame);
        if (effect != null && scripts.placeSpawn(effect, x, y, z)) {
            objects.add(effect);
            scripts.schedule(effect, List.of(0x2d), ticks);
        }
    }

    private void wound(ObjectEntry target, int damage) {
        if (scripts == null || target.tz != 0 || random.nextInt(10) >= damage) {
            return;
        }
        for (ObjectEntry item : target.currentChunk.objects) {
            if (item.shapeIndex == 912 && item.tx == target.tx && item.ty == target.ty) {
                return;
            }
        }
        temporaryEffect(912, random.nextInt(4), ActorMotion.x(target), ActorMotion.y(target), 0, 300);
    }

    void registerCreature(ObjectEntry creature) {
        actors.put(creature.npc.id, creature);
        properties.put(creature, creature.npc.properties.clone());
        objects.add(creature);
        if (simulation != null) {
            simulation.registerCreature(creature);
        }
        creature.equipmentChanged = scripts::equipmentChanged;
        scripts.registerCreature(creature);
        if (inventory.record(creature).monster.startsInvisible) {
            setFlag(creature, StatusEffects.INVISIBLE, true);
        }
    }

    void destroy(ObjectEntry object) {
        for (ObjectEntry child : new ArrayList<>(object.contents)) {
            Corpses.place(inventory, object, child);
            registerPlaced(child);
        }
        remove(object);
    }

    void despawn(ObjectEntry object) {
        for (ObjectEntry child : new ArrayList<>(object.contents)) {
            despawn(child);
        }
        remove(object);
    }

    void remove(ObjectEntry object) {
        if (scripts != null) {
            scripts.forgetObject(object);
        }
        oppressors.remove(object);
        oppressors.values().removeIf(other -> other == object);
        effects.clear(object);
        if (object.npc != null && object.npc.generated()) {
            if (simulation != null) {
                simulation.unregisterCreature(object);
            }
            if (scripts != null) {
                scripts.unregisterCreature(object);
            }
            actors.remove(object.npc.id);
            flags.remove(object);
            properties.remove(object);
            schedules.remove(object);
            alignments.remove(object);
            if (lastCreated == object) {
                lastCreated = null;
            }
        }
        if (object.npc == null) {
            flags.remove(object);
        }
        Inventory.detach(object);
        objects.removeIf(entry -> entry == object);
    }

    UsecodeWorld(GameData.Region[][] regions, List<GameData.ShapeRecord> records) {
        this(regions, records, null);
    }

    UsecodeWorld(GameData.Region[][] regions, Inventory inventory) {
        this(regions, inventory.records, inventory);
    }

    private UsecodeWorld(GameData.Region[][] regions, List<GameData.ShapeRecord> records, Inventory inventory) {
        for (GameData.Region[] row : regions) {
            if (row != null) {
                for (GameData.Region region : row) {
                    if (region == null) {
                        continue;
                    }
                    for (GameData.Chunk[] chunks : region.chunks) {
                        for (GameData.Chunk chunk : chunks) {
                            if (chunk == null) {
                                continue;
                            }
                            objects.addAll(chunk.objects);
                            for (ObjectEntry object : chunk.objects) {
                                if (object.npc != null) {
                                    if (object.contents.isEmpty()) {
                                        object.contents.addAll(object.npc.inventory);
                                        for (ObjectEntry item : object.contents) {
                                            item.owner = object;
                                        }
                                        Equipment.initialize(object, records);
                                    }
                                    actors.put(object.npc.id, object);
                                    long value = object.npc.met ? 1L << 28 : 0;
                                    int status = object.npc.status;
                                    int[] sourceBits = {7, 8, 9, 15, 11, 12, 13, 14};
                                    int[] targetBits = {1, 2, 3, 4, 6, 7, 8, 9};
                                    for (int n = 0; n < sourceBits.length; n++) {
                                        if (targetBits[n] != 4 && (status & 1 << sourceBits[n]) != 0) {
                                            value |= 1L << targetBits[n];
                                        }
                                    }
                                    flags.put(object, value);
                                    properties.put(object, object.npc.properties.clone());
                                }
                            }
                        }
                    }
                }
            }
        }
        avatar = actors.get(0);
        this.inventory = inventory == null ? new Inventory(records, avatar) : inventory;
        for (ObjectEntry actor : actors.values()) {
            effects.initialize(actor, rawFlags(actor));
        }
    }

    ObjectEntry actor(Object ref) {
        ref = first(ref);
        if (ref instanceof ObjectEntry) {
            return (ObjectEntry) ref;
        }
        int value = integer(ref);
        return value == -356 ? avatar : value < 0 ? actors.get(-value) : null;
    }

    List<ObjectEntry> actors() {
        List<ObjectEntry> result = new ArrayList<>(actors.values());
        result.sort(java.util.Comparator.comparingInt(o -> o.npc.id));
        return result;
    }

    void bindSimulation(NpcSimulation simulation) {
        this.simulation = simulation;
    }

    void partyArrived() {
        if (simulation != null) {
            simulation.partyArrived();
        }
    }

    boolean isParty(ObjectEntry actor) {
        return (flags.getOrDefault(actor, 0L) & 1L << 6) != 0;
    }

    int alignment(ObjectEntry actor) {
        return alignments.getOrDefault(actor, actor.npc.status >> 3 & 3);
    }

    ObjectEntry oppressor(ObjectEntry actor) {
        return oppressors.get(actor);
    }

    ScriptedCombat scriptedCombat() {
        return simulation == null ? null : simulation.scriptedCombat;
    }

    void playSound(int effect) {
        if (simulation != null) {
            simulation.combat.playSound(effect);
        }
    }

    int combatAlignment(ObjectEntry actor) {
        if (actor == avatar) {
            return CombatAI.GOOD;
        }
        return effects.alignment(actor, isParty(actor) ? CombatAI.GOOD : alignment(actor));
    }

    int[] actorProperties(ObjectEntry actor) {
        return properties.get(actor).clone();
    }

    CombatResolver.Stats combatStats(ObjectEntry actor) {
        return combatStats(actor, 1);
    }

    CombatResolver.Stats combatStats(ObjectEntry actor, int distance) {
        return new CombatResolver.Stats(this, inventory, actor, distance);
    }

    boolean hasCombatant(ObjectEntry actor) {
        return actor != null && actor.currentChunk != null && !actor.hidden && properties.containsKey(actor) && !isDead(actor);
    }

    int strength(ObjectEntry actor) {
        return properties.get(actor)[0];
    }

    int dexterity(ObjectEntry actor) {
        return properties.get(actor)[1];
    }

    int health(ObjectEntry actor) {
        return properties.get(actor)[3];
    }

    void recoverConsciousness(ObjectEntry actor) {
        if (!isDead(actor) && health(actor) <= 0 && (objectFlags(actor) & (1L << 8)) == 0) {
            properties.get(actor)[3]++;
        }
    }

    boolean canTakeCombatDamage(ObjectEntry target) {
        return hasCombatant(target) && (health(target) > 0 || target != avatar && !isParty(target));
    }

    void poisonPulse(ObjectEntry actor, int damage) {
        CombatResolver.Stats stats = combatStats(actor);
        if ((stats.immunity & 8) != 0) {
            return;
        }
        boolean notify = actor == avatar || isParty(actor);
        int lost = applyCombatDamage(null, actor, (stats.vulnerability & 8) != 0 ? damage * 2 : damage, 3);
        if (notify && lost > 0) {
            progress.accept(name(actor) + "  Poison -" + lost);
        }
    }

    int applyCombatDamage(ObjectEntry target, int damage) {
        return applyCombatDamage(null, target, damage);
    }

    int applyCombatDamage(ObjectEntry attacker, ObjectEntry target, int damage) {
        return applyCombatDamage(attacker, target, damage, 0);
    }

    int applyCombatDamage(ObjectEntry attacker, ObjectEntry target, int damage, int type) {
        return applyCombatDamage(attacker, target, damage, type, false);
    }

    private int applyCombatDamage(ObjectEntry attacker, ObjectEntry target, int damage, int type, boolean kill) {
        if (damage <= 0 || !(kill ? hasCombatant(target) : canTakeCombatDamage(target))) {
            return 0;
        }
        int[] stats = properties.get(target);
        int previous = stats[3];
        int remaining = kill ? -stats[0] / 3 - 1 : Math.max(-50, previous - damage);

        if (!kill && remaining <= 0 && (objectFlags(target) & (1L << 29)) != 0) {
            trigger(target, 7);
            return 0;
        }
        MonsterData info = inventory.record(target).monster;
        if (!kill && info != null && info.cannotDie) {
            return 0;
        }
        stats[3] = remaining;
        if (!kill && type == 0 && info != null && !info.bloodless) {
            wound(target, damage);
        }

        if (remaining > 0 && info != null && info.splits && (info.vulnerable & (1 << type)) == 0) {
            spawnNear(target, target.shapeIndex, combatAlignment(target), true);
        }
        if (remaining <= 0 && (previous > 0 || isDead(target))) {

            if (previous > 0 && !asleep(target) && attacker != null && attacker != target) {
                awardExperience(attacker, Progression.combatScore(target, stats, inventory));
            }
            writeFlag(target, 1, !isDead(target));
            if (simulation != null) {
                simulation.knockDown(target);
            }
            if (isDead(target)) {
                if (scripts != null && target.shapeIndex == 506) {
                    scripts.enqueue(avatar, 506, Usecode.INTERNAL);
                } else if (scripts != null && target.shapeIndex == 504
                        && inventory.count(List.of(target), 797, 241, 4) > 0) {
                    scripts.dragonDeath(target);
                    if (target.currentChunk == null) {
                        return previous - remaining;
                    }
                }
                if (target == avatar && scripts != null && scripts.beginDeath()) {
                    return previous - remaining;
                }
                leaveBody(target);
                if (target.npc.generated() && target != avatar && !isParty(target)) {
                    // Keep world coordinates for the final combat impact after detaching.
                    int tx = ActorMotion.x(target), ty = ActorMotion.y(target);
                    remove(target);
                    target.tx = tx;
                    target.ty = ty;
                }
            }
        }
        return previous - remaining;
    }

    List<ObjectEntry> deadPartyNear(ObjectEntry center) {
        List<ObjectEntry> result = new ArrayList<>();
        if (center == null || center.currentChunk == null) {
            return result;
        }
        for (ObjectEntry actor : actors()) {
            if (isParty(actor) && canResurrect(actor) && CombatAI.distance(center, actor.body) < 50) {
                result.add(actor);
            }
        }
        return result;
    }

    boolean canResurrect(ObjectEntry actor) {
        return actor != null && actor != avatar && actor.defeated && actor.npc != null
                && !actor.npc.generated() && !actor.npc.dead && actor.body != null
                && actor.body.corpse && actor.body.owner == null && actor.body.currentChunk != null;
    }

    private ObjectEntry ownerOfBody(ObjectEntry body) {
        if (body != null && body.corpse) {
            for (ObjectEntry actor : actors.values()) {
                if (actor.body == body && canResurrect(actor)) {
                    return actor;
                }
            }
        }
        return null;
    }

    void resurrect(ObjectEntry body) {
        ObjectEntry actor = ownerOfBody(body);
        if (actor == null || simulation == null || !simulation.moveToBody(actor, body)) {
            return;
        }
        actor.body = null;
        for (ObjectEntry item : new ArrayList<>(body.contents)) {
            Inventory.detach(item);
            item.owner = actor;
            actor.contents.add(item);
        }
        Equipment.initialize(actor, inventory.records);
        remove(body);
        actor.defeated = false;
        actor.hidden = false;
        int[] stats = properties.get(actor);
        stats[3] = stats[0];
        effects.clear(actor);
        for (int bit : new int[]{1, 2, 3, 7, 8, 9, 16, 31}) {
            writeFlag(actor, bit, false);
        }
        int schedule = isParty(actor) ? NpcSimulation.FOLLOW : NpcSimulation.LOITER;
        schedules.put(actor, schedule);
        if (isParty(actor)) {
            simulation.partyChanged(actor, true);
        } else {
            simulation.setSchedule(actor, schedule);
        }
        if (scripts != null) {
            scripts.schedule(actor, List.of(0x6e, 0x6d, 0x61), 1);
        }
    }

    private void leaveBody(ObjectEntry actor) {
        effects.clear(actor);
        actor.defeated = true;
        actor.hidden = true;
        MonsterData info = inventory.record(actor).monster;
        ObjectEntry body = info != null && info.noBody ? null
                : Corpses.forActor(inventory, actor, actor == avatar || isParty(actor));
        if (body != null) {
            body.frameIndex |= actor.frameIndex & 32;
            Corpses.place(inventory, actor, body);
            objects.add(body);
            if (body.corpse) {
                actor.body = body;
            }
        }

        for (ObjectEntry item : inventory.find(List.of(actor), -1, -1, -1)) {
            GameData.ShapeRecord shape = inventory.record(item);
            if (shape != null && shape.readySpell) {
                remove(item);
            }
        }
        for (ObjectEntry item : new ArrayList<>(actor.contents)) {
            if (actor.body == null) {
                Corpses.place(inventory, actor, item);
                objects.add(item);
            } else {
                Inventory.detach(item);
                item.owner = actor.body;
                actor.body.contents.add(item);
            }
        }
    }

    boolean asleep(ObjectEntry actor) {
        return (objectFlags(actor) & 2) != 0;
    }

    boolean isDead(ObjectEntry actor) {
        int[] stats = properties.get(actor);
        return actor.defeated || actor.npc.dead || stats != null && stats[3] < -(stats[0] / 3);
    }

    boolean cannotAct(ObjectEntry actor, boolean sleepingSchedule) {
        long value = flags.getOrDefault(actor, 0L);

        int[] stats = properties.get(actor);
        return isDead(actor) || stats != null && stats[0] > 0 && stats[3] <= 0
                || (value & 1L << 7) != 0 || !sleepingSchedule && (value & 1L << 1) != 0;
    }

    int persistentFrame(ObjectEntry actor) {
        return simulation != null && simulation.combat.attacking(actor) ? actor.frameIndex & 48 : actor.frameIndex;
    }

    void sleeping(ObjectEntry actor, boolean sleeping) {
        if (simulation == null || simulation.wakeAt(actor) == 0) {
            writeFlag(actor, 1, sleeping);
        }
    }

    static String name(ObjectEntry object) {
        if (object == null || object.npc == null) {
            return "Someone";
        }
        String name = object.npc.name.replace('_', ' ').trim();
        return name.isEmpty() ? "Character " + object.npc.id : name;
    }

    ObjectEntry faceActor(Object speaker) {
        if (speaker instanceof Number) {
            int id = Math.abs(integer(speaker));
            return actors.get(id == 356 ? 0 : id);
        }
        return actor(speaker);
    }

    @Override
    public Object intrinsic(int id, Object[] args, Object caller) {
        ObjectEntry object = args.length > 0 ? actor(args[0]) : null;
        if (object == null && args.length > 0 && first(args[0]) instanceof Number && caller instanceof ObjectEntry) {
            int ref = integer(args[0]);
            ObjectEntry current = (ObjectEntry) caller;
            if (ref > 0 && (ref == current.shapeIndex || ref == 0x269)) {
                object = current;
            }
        }
        int value = args.length > 1 ? integer(args[1]) : 0;
        Intrinsic intrinsic = Intrinsic.fromId(id);
        switch (intrinsic) {
            case GET_RANDOM:
                return integer(args[0]) <= 0 ? 0 : 1 + random.nextInt(integer(args[0]));
            case EXECUTE_USECODE_ARRAY:
            case DELAYED_EXECUTE_USECODE_ARRAY:
                if (scripts == null) {
                    throw new IllegalStateException("No Usecode scheduler");
                }
                return bool(scripts.schedule(object, list(args[1]), intrinsic == Intrinsic.EXECUTE_USECODE_ARRAY ? 1 : integer(args[2])));
            case HALT_SCHEDULED:
                if (scripts != null) {
                    scripts.halt(object);
                }
                return 0;
            case NAP_TIME: // nap_time
                if (simulation != null && object != null) {
                    simulation.approachObject(object, x(object), y(object), object.tz, 0, 0);
                }
                return 0;
            case ADVANCE_TIME:
                if (simulation != null) {
                    simulation.advanceTime(integer(args[0]));
                }
                return 0;
            case FADE_PALETTE:
                if (simulation != null) {
                    simulation.fade(integer(args[2]) == 0);
                }
                return 0;
            case IS_NOT_BLOCKED: {
                List<Object> pos = list(args[0]);
                return bool(scripts != null && pos.size() >= 3 && scripts.hasRoom(lastCreated, value,
                        integer(args[2]), integer(pos.get(0)), integer(pos.get(1)), integer(pos.get(2))));
            }
            case PATH_RUN_USECODE: {
                List<Object> pos = list(args[0]);
                ObjectEntry target = actor(args[2]);
                return bool(simulation != null && target != null && pos.size() >= 3
                        && simulation.approachObject(target, integer(pos.get(0)), integer(pos.get(1)),
                                integer(pos.get(2)), value, integer(args[3])));
            }
            case FLASH_MOUSE:
                if (scripts != null) {
                    message("I cannot reach that spot.");
                }
                return 0;
            case SET_PATH_FAILURE:
                if (simulation != null) {
                    simulation.pathFailure(integer(args[0]), actor(args[1]), integer(args[2]));
                }
                return 0;
            case CALL_GUARDS:
                callGuards(false);
                return 0;
            case ATTACK_AVATAR:
                callGuards(true);
                return 0;
            case OBJ_SPRITE_EFFECT:
                if (object != null) {
                    spriteEffect.accept(object, args);
                }
                return 0;
            case SPRITE_EFFECT:
                spriteEffect.accept(null, args);
                return 0;
            case STOP_TIME:
                stoppedSeconds = Math.max(stoppedSeconds, integer(args[0]) * .25);
                return 0;
            case SET_CAMERA:
                cameraActor = object == avatar ? null : object;
                return 0;
            case VIEW_TILE:
            case DISPLAY_AREA: {
                List<Object> view = list(args[0]);
                if (scripts != null && view.size() >= 2) {
                    (intrinsic == Intrinsic.DISPLAY_AREA ? scripts.viewArea : scripts.viewTile).accept(new int[]{
                        integer(view.get(0)), integer(view.get(1)), view.size() > 2 ? integer(view.get(2)) : 0});
                }
                return 0;
            }
            case START_SPEECH:
            case START_BLOCKING_SPEECH:
                startSpeech(integer(args[0]));
                return 0;
            case RUN_ENDGAME:
                outcome = integer(args[0]) != 0 ? Outcome.SAVED : Outcome.LEFT;
                return 0;
            case RESTART_GAME:
                outcome = Outcome.RESTART;
                return 0;
            case UNKNOWN_83: // Unknown
                return 0;
            case UNKNOWN_70: // Unused
                return 0;
            case FIND_NEAREST: {
                final ObjectEntry center = object == null ? null : Inventory.outermost(object);
                List<Object> candidates = nearby(center, value, integer(args[2]), 32);
                candidates.sort(java.util.Comparator.comparingInt(v -> Math.max(Math.abs(x((ObjectEntry) v) - x(center)), Math.abs(y((ObjectEntry) v) - y(center)))));
                return candidates.isEmpty() ? 0 : candidates.get(0);
            }
            case SET_ITEM_SHAPE:
                if (object != null) {
                    object.shapeIndex = value;
                    if (scripts != null) {
                        scripts.refreshFrame(object);
                    }
                }
                return 0;
            case GET_MUSIC_TRACK:
                return scripts == null ? -1 : scripts.musicTrack();
            case PLAY_MUSIC:
                if (scripts != null) {
                    scripts.playMusic(integer(args[0]));
                }
                return 0;
            case PLAY_SOUND_EFFECT:
            case PLAY_SOUND_EFFECT2:
                playSound(integer(args[0]));
                return 0;
            case SET_LIGHT:
            case SET_TIME_PALETTE:
                return 0;
            case CLOSE_GUMPS:
                if (gumps != null) {
                    gumps.close(null);
                }
                return 0;
            case CLOSE_GUMP:
                if (gumps != null && object != null) {
                    gumps.close(object);
                }
                return 0;
            case DIE_ROLL: {
                int min = Math.min(integer(args[0]), integer(args[1])), max = Math.max(integer(args[0]), integer(args[1]));
                return min + random.nextInt(Math.max(1, max - min + 1));
            }
            case GET_ITEM_SHAPE:
                return object == null ? 0 : object.shapeIndex;
            case GET_ITEM_FRAME:
                return object == null ? 0 : object.frameIndex & 31;
            case GET_ITEM_FRAME_ROT:
                return object == null ? 0 : object.frameIndex;
            case SET_ITEM_FRAME:
            case SET_ITEM_FRAME_ROT:
                if (object != null) {
                    object.frameIndex = intrinsic == Intrinsic.SET_ITEM_FRAME ? (object.frameIndex & 32) | (value & 31) : value;
                    if (scripts != null) {
                        scripts.refreshFrame(object);
                    }
                }
                return 0;
            case GET_ITEM_QUALITY:
                return object == null ? 0 : object.quality;
            case SET_ITEM_QUALITY:
                if (object != null) {
                    object.quality = value;
                }
                return bool(object != null);
            case GET_ITEM_QUANTITY:
                return inventory.quantity(object);
            case SET_ITEM_QUANTITY:
                return bool(inventory.setQuantity(object, value));
            case GET_OBJECT_POSITION:
                return position(object == null ? null : Inventory.outermost(object));
            case GET_DISTANCE: {
                ObjectEntry other = actor(args[1]);
                return object == null || other == null ? 0 : Math.max(Math.abs(x(object) - x(other)), Math.abs(y(object) - y(other)));
            }
            case DIRECTION_FROM:
            case FIND_DIRECTION: {
                List<Object> from = coordinates(args[0]), to = coordinates(args[1]);
                if (from.size() < 2 || to.size() < 2) {
                    return 0;
                }
                double angle = Math.atan2(integer(to.get(0)) - integer(from.get(0)),
                        integer(from.get(1)) - integer(to.get(1)));
                return (int) Math.round(angle * 4 / Math.PI) & 7;
            }
            case GET_NPC_OBJECT:
                if (args[0] instanceof List) {
                    List<Object> result = new ArrayList<>();
                    for (Object v : list(args[0])) {
                        result.add(actor(v));
                    }
                    return result;
                }
                return object;
            case GET_SCHEDULE_TYPE:
                return object == null || object.npc == null ? 0 : simulation != null ? simulation.scheduleType(object) : schedules.getOrDefault(object, object.npc.schedule);
            case SET_SCHEDULE_TYPE:
                if (object != null && object != avatar) {
                    schedules.put(object, value);
                    if (simulation != null) {
                        simulation.setSchedule(object, value);
                    }
                }
                return 0;
            case ADD_TO_PARTY:
                if (object != null) {
                    setFlag(object, 6, true);
                }
                return bool(object != null);
            case REMOVE_FROM_PARTY:
                if (object != null) {
                    leaveParty(object);
                }
                return bool(object != null);
            case GET_NPC_PROP:
                return object != null && properties.containsKey(object) && value >= 0 && value < 12 ? properties.get(object)[value] : 0;
            case SET_NPC_PROP:
                if (object != null && properties.containsKey(object) && value >= 0 && value < 12) {
                    int[] stats = properties.get(object);
                    int delta = integer(args[2]);
                    if (value == Progression.EXPERIENCE) {
                        awardExperience(object, delta);
                        return 1;
                    }
                    if (value == Progression.TRAINING) {
                        int remaining = stats[value] + delta;
                        if (remaining >= 0) {
                            stats[value] = Math.min(Progression.MAX_TRAINING, remaining);
                        }
                        return 1;
                    }
                    if (value == 3 && delta > 0) {
                        heal(object, delta);
                        return 1;
                    }
                    stats[value] += delta;
                    if (value == 4 || value == 6) {
                        stats[value] = Math.min(30, stats[value]);
                    }
                    if (value == 5 || value == 6) {
                        stats[5] = Math.max(0, Math.min(stats[5], stats[6]));
                    }
                    if (value == 9) {
                        stats[9] = Math.max(0, Math.min(31, stats[9]));
                    }
                }
                return 1;
            case GET_AVATAR_REF:
                return avatar;
            case GET_PARTY_LIST:
            case GET_PARTY_LIST2:
                return partyMembers();
            case CREATE_NEW_OBJECT:
                lastCreated = inventory.create(integer(args[0]), 0, 0);
                return lastCreated;
            case SET_LAST_CREATED:
                lastCreated = object;
                return object;
            case UPDATE_LAST_CREATED:
                if (lastCreated == null || scripts == null) {
                    return 0;
                }
                List<Object> tile = list(args[0]);
                if (tile.size() == 1 && integer(args[0]) == -358) {
                    remove(lastCreated);
                    lastCreated = null;
                    return 1;
                }
                if (tile.size() < 2 || !scripts.place(lastCreated, integer(tile.get(0)), integer(tile.get(1)),
                        tile.size() > 2 ? integer(tile.get(2)) : 0)) {
                    return 0;
                }
                lastCreated = null;
                return 1;
            case GIVE_LAST_CREATED:
                return bool(inventory.transfer(lastCreated, object));
            case GET_NPC_NAME:
                if (args[0] instanceof List) {
                    List<String> names = new ArrayList<>();
                    for (Object ref : list(args[0])) {
                        ObjectEntry member = actor(ref);
                        if (member != null) {
                            names.add(name(member));
                        }
                    }
                    return names;
                }
                return name(object);
            case COUNT_OBJECTS:
                return inventory.count(inventoryRoots(args[0]), value, integer(args[2]), integer(args[3]));
            case FIND_OBJECT: {
                List<ObjectEntry> found = inventory.find(inventoryRoots(args[0]), value, integer(args[2]), integer(args[3]));
                return found.isEmpty() ? 0 : found.get(0);
            }
            case GET_CONT_ITEMS:
                return new ArrayList<Object>(inventory.find(inventoryRoots(args[0]), value, integer(args[2]), integer(args[3])));
            case REMOVE_PARTY_ITEMS:
                return bool(inventory.remove(inventoryRoots(-357), integer(args[0]), value, integer(args[2]), integer(args[3])));
            case ADD_PARTY_ITEMS:
                return inventory.addParty(partyMembers(), integer(args[0]), value, integer(args[2]), integer(args[3]));
            case NPC_NEARBY:
                return bool(object != null && avatar != null && Math.abs(x(object) - x(avatar)) < 40 && Math.abs(y(object) - y(avatar)) < 40);
            case FIND_NEARBY_AVATAR:
                return nearby(avatar, integer(args[0]), 192, 32);
            case IS_NPC:
                return bool(object != null && object.npc != null);
            case CLICK_ON_ITEM: // click_on_item
                return Usecode.Wait.TARGET;
            case FIND_NEARBY:
                int mask = args.length > 3 ? integer(args[3]) : 0;
                if (args[0] instanceof List && list(args[0]).size() >= 3) {
                    List<Object> pos = list(args[0]);
                    if (pos.size() == 4) {
                        return nearby(null, integer(pos.get(1)), integer(pos.get(2)), value,
                                integer(args[2]), mask, -359, -359);
                    }
                    return nearby(null, integer(pos.get(0)), integer(pos.get(1)), value, integer(args[2]), mask,
                            pos.size() >= 4 ? integer(pos.get(3)) : -359, pos.size() >= 5 ? integer(pos.get(4)) : -359);
                }
                return nearby(object == null ? null : Inventory.outermost(object), value, integer(args[2]), mask);
            case IS_DEAD:
                return bool(object != null && object.npc != null && isDead(object));
            case GAME_HOUR:
                return gameMinutes() / 60 % 24;
            case GAME_MINUTE:
                return gameMinutes() % 60;
            case GET_NPC_NUMBER:
                return object == null || object.npc == null ? 0 : object == avatar ? -356 : -object.npc.id;
            case PART_OF_DAY:
                return gameMinutes() / 180 % 8;
            case GET_ALIGNMENT:
                return object == null || object.npc == null ? 0 : combatAlignment(object);
            case SET_ALIGNMENT:
                if (object != null) {
                    alignments.put(object, value);
                }
                return 0;
            case MOVE_OBJECT:
                return bool(moveObject(args[0], object, list(args[1])));
            case SIT_DOWN:
                if (simulation != null) {
                    simulation.sitDown(object, actor(args[1]));
                }
                return 0;
            case ITEM_SAY_7F:
                if (gumps != null && gumps.open() && object != null) {
                    gumps.say(object, Usecode.cleanText(string(args[1])));
                    return 0;
                }
            case ITEM_SAY:
                if (scripts != null && object != null) {
                    scripts.say(object, string(args[1]));
                }
                return 0;
            case REMOVE_NPC:
                if (object != null && object.npc != null && object != avatar) {
                    setFlag(object, 6, false);
                    schedules.put(object, NpcSimulation.WAIT);
                    if (simulation != null) {
                        simulation.interruptCombat(object, true);
                        simulation.setSchedule(object, NpcSimulation.WAIT);
                    }
                    object.hidden = true;
                    oppressors.remove(object);
                    if (scripts != null) {
                        scripts.forgetObject(object);
                    }
                }
                return 0;
            case SET_TO_ATTACK:
                return bool(simulation != null && scriptedCombat().prepare(object, args[1], integer(args[2]), actor(caller)));
            case SUMMON:
                ObjectEntry summoner = actor(caller);
                int side = summoner == null || summoner.npc == null ? CombatAI.GOOD : combatAlignment(summoner);
                ObjectEntry center = summoner != null && isParty(summoner) ? summoner : avatar;
                ObjectEntry summon = spawnNear(center, integer(args[0]), side, false);
                return summon == null ? 0 : summon;
            case CLONE:
                if (object != null && object.npc != null && hasCombatant(object)) {
                    ObjectEntry copy = spawnNear(object, object.shapeIndex, CombatAI.GOOD, true);
                    return copy == null ? 0 : copy;
                }
                return 0;
            case KILL_NPC:
                if (object != null && object.npc != null) {
                    applyCombatDamage(null, object, 1, 0, true);
                }
                return 0;
            case ROLL_TO_WIN:
                return bool(CombatResolver.wins(random.nextInt(30), integer(args[0]), value));
            case SET_ATTACK_MODE:
                if (object != null && object.npc != null && value >= 0 && value <= 9) {
                    object.npc.attackMode = value;
                    if (simulation != null) {
                        simulation.interruptCombat(object, false);
                    }
                }
                return 0;
            case SET_OPPRESSOR: {
                ObjectEntry other = actor(args[1]);
                if (object != null && object.npc != null && object != other) {
                    if (other == null || other.npc == null) {
                        oppressors.remove(object);
                    } else {
                        oppressors.put(object, other);
                    }
                    if (simulation != null) {
                        simulation.interruptCombat(object, false);
                    }
                }
                return 0;
            }
            case ATTACK_OBJECT:
                return bool(simulation != null && scriptedCombat().attack(object, actor(args[1]), integer(args[2])));
            case EARTHQUAKE:
                if (simulation != null) {
                    scriptedCombat().quake = Math.min(5f, Math.max(0, integer(args[0])) * .1f);
                }
                return 0;
            case WIZARD_EYE:
                if (scripts != null) {
                    scripts.wizardEye.accept(integer(args[0]));
                }
                return 0;
            case TELEKENESIS:
                if (scripts != null) {
                    scripts.telekinesisFunction = integer(args[0]);
                }
                return 0;
            case MARK_VIRTUE_STONE:
                if (object != null && object.shapeIndex == 330) {
                    ObjectEntry outer = Inventory.outermost(object);
                    object.markStone(x(outer), y(outer), outer.tz);
                }
                return 0;
            case RECALL_VIRTUE_STONE:
                if (object == null || object.shapeIndex != 330 || object.stoneDestination == 0 || scripts == null) {
                    return 0;
                }
                if (object.owner == null) {
                    for (ObjectEntry member : partyMembers()) {
                        if (inventory.transfer(object, member)) {
                            break;
                        }
                    }
                    if (object.owner == null) {
                        return 0;
                    }
                }
                int destination = object.stoneDestination;
                return bool(scripts.relocate(avatar, destination & 4095, destination >>> 12 & 4095, destination >>> 24 & 15, true));
            case ARMAGEDDON:
                armageddon();
                return 0;
            case LIGHTNING:
                if (simulation != null) {
                    scriptedCombat().flash = .18f;
                }
                return 0;
            case APPLY_DAMAGE: {
                ObjectEntry victim = actor(args[3]);
                if (victim == null || simulation == null) {
                    return 0;
                }
                scriptedCombat().damage(victim, integer(args[0]), value, integer(args[2]), true);
                return 1;
            }
            case REDUCE_HEALTH:
                if (simulation != null) {
                    scriptedCombat().damage(object, 0, value, integer(args[2]), false);
                }
                return 0;
            case FIRE_PROJECTILE:
                if (simulation != null) {
                    scriptedCombat().fire(object, value, integer(args[2]), integer(args[3]),
                            integer(args[4]), integer(args[5]));
                }
                return 0;
            case GET_LIFT:
                return object == null ? 0 : object.tz;
            case SET_LIFT:
                if (object != null && object.currentChunk != null && value >= 0 && value < 20) {
                    object.tz = value;
                }
                return 0;
            case GET_WEATHER:
                return weather.type();
            case SET_WEATHER:
                weather.set(integer(args[0]), 15, gameMinutes(), null);
                return 0;
            case RESURRECT: {
                ObjectEntry deceased = ownerOfBody(object);
                if (deceased == null || scripts == null || simulation == null) {
                    return 0;
                }
                scripts.schedule(object, List.of(0x81), 1);
                return deceased;
            }
            case ADD_SPELL: {
                ObjectEntry book = actor(args[2]);
                return bool(book != null && book.spellbook != null && book.spellbook.learn(integer(args[0])));
            }
            case CAUSE_LIGHT:
                weather.addLight(integer(args[0]), gameMinutes());
                return 0;
            case IS_PC_FEMALE:
                return bool(avatar != null && avatar.shapeIndex == 989);
            case IS_PC_INSIDE:
                return bool(scripts != null && scripts.inside());
            case SET_ORRERY:
                setOrrery(list(args[0]), value);
                return 0;
            case GET_TIMER:
                return timers.containsKey(integer(args[0])) ? gameMinutes() / 60 - timers.get(integer(args[0])).intValue() : random.nextInt(13);
            case SET_TIMER:
                timers.put(integer(args[0]), (long) gameMinutes() / 60);
                return 0;
            case WEARING_FELLOWSHIP:
                return bool(readied(avatar, 10, 955, 1));
            case MOUSE_EXISTS:
                return 1;
            case IS_READIED:
                return bool(readied(object, Equipment.normalize(Equipment.fromBlackGate(value)), integer(args[2]), integer(args[3])));
            case GET_SPEECH_TRACK:
                return speechTrack;
            case GET_BARGE: {
                ObjectEntry b = barges == null ? null : barges.under(object);
                return b == null ? 0 : b;
            }
            case ON_BARGE:
                return bool(barges != null && barges.aboard());
            case SET_BARGE_DIR:
                if (barges != null && object != null && object.shapeIndex == Shapes.BARGE) {
                    barges.face(object, value);
                }
                return 0;
            case IN_USECODE:
                return bool(scripts != null && scripts.scheduled(object));
            case IN_GUMP_MODE:
                return bool(gumps != null && gumps.open());
            case IS_WATER:
                return bool(scripts != null && scripts.water(list(args[0])));
            case IN_COMBAT:
                return bool(simulation != null && simulation.controls != null && simulation.controls.active);
            case GET_CONTAINER:
                return object == null ? 0 : object.owner;
            case REMOVE_ITEM:
                if (object != null) {
                    remove(object);
                }
                return bool(object != null);
            case GET_ITEM_FLAG:
                if (value == 6 && object != null && object == avatar) {
                    return 1;
                }
                if (object != null && object.npc != null && (value == 13 || value == 14)) {
                    MonsterData info = inventory.record(object).monster;
                    if (info != null) {
                        return bool(value == 13 ? info.powerSafe : info.deathSafe);
                    }
                }
                if (barges != null) {
                    if (value == 10 || value == 26) {
                        return bool(barges.moving(object));
                    }
                    if (value == 20) {
                        return barges.sailor == null ? 0 : barges.sailor;
                    }
                    if (value == 21) {
                        return bool(barges.canLand(object));
                    }
                    if (value == 24) {
                        return bool(object != null && inventory.record(object).isSolid());
                    }
                }
                if (value == 11 && object != null && object.owner != null) {
                    ObjectEntry holder = Inventory.outermost(object);
                    if (holder == avatar || isParty(holder)) {
                        return 1;
                    }
                }
                return object == null ? 0 : bool((objectFlags(object) & 1L << value) != 0);
            case SET_ITEM_FLAG:
            case CLEAR_ITEM_FLAG:
                if (object != null) {
                    if (barges != null && (value == 10 || value == 26)) {
                        barges.activate(object, intrinsic == Intrinsic.SET_ITEM_FLAG);
                    } else if (barges != null && value == 20) {
                        barges.sailor = intrinsic == Intrinsic.SET_ITEM_FLAG ? object : null;
                    } else {
                        setFlag(object, value, intrinsic == Intrinsic.SET_ITEM_FLAG);
                    }
                }
                return 0;
            case GET_DEAD_PARTY: {
                List<ObjectEntry> bodies = new ArrayList<>();
                for (ObjectEntry deceased : deadPartyNear(object)) {
                    bodies.add(deceased.body);
                }
                return bodies;
            }
            case A_OR_AN:
                return "a";
            default:
                throw new UnsupportedOperationException(String.format("Game action %02X is not implemented yet", id));
        }
    }

    void setFlag(ObjectEntry object, int bit, boolean on) {
        setFlag(object, bit, on, CombatAI.GOOD);
    }

    void setFlag(ObjectEntry object, int bit, boolean on, int allegiance) {
        if (object.npc != null) {
            if (on) {
                GameData.ShapeRecord shape = inventory.record(object);
                if (shape != null && shape.monster != null
                        && CombatResolver.Effect.immune(shape.monster.powerImmunity, bit)) {
                    return;
                }
            }
            effects.change(object, bit, on, allegiance);
            if (simulation != null && !isDead(object)
                    && (bit == StatusEffects.CHARM || on && (bit == 1 || bit == StatusEffects.PARALYSIS))) {
                simulation.interruptCombat(object, bit == StatusEffects.CHARM);
            }
        }
        writeFlag(object, bit, on);
        if (bit == 1 && object.npc != null && simulation != null) {
            simulation.timedSleep(object, on);
        }
    }

    private void writeFlag(ObjectEntry object, int bit, boolean on) {
        if (bit < 0 || bit > 63) {
            throw new IllegalArgumentException("Invalid item flag");
        }
        if (bit == 18 && !on) {
            object.temporary = false;
        }
        if (bit == 16 && object == avatar) {
            object.hidden = on;
        }
        long old = flags.getOrDefault(object, 0L);
        flags.put(object, on ? old | 1L << bit : old & ~(1L << bit));
        if (simulation != null && bit == 6 && ((old & 1L << bit) != 0) != on) {
            simulation.partyChanged(object, on);
        }
    }

    int gameMinutes() {
        if (simulation != null) {
            return simulation.gameMinutes();
        }
        return 6 * 60 + (int) ((System.currentTimeMillis() - started) / 5000);
    }

    boolean canAccessContainer(ObjectEntry container, WorldCollision collision) {
        if (inventory.carried(container)) {
            return true;
        }
        if (container == null || !container.corpse) {
            return collision.canReach(avatar, container);
        }
        for (ObjectEntry member : partyMembers()) {
            if (!cannotAct(member, false) && collision.canReach(member, container)) {
                return true;
            }
        }
        return false;
    }

    List<ObjectEntry> merchantBooks() {
        return SpellCasting.books(inventory, partyMembers());
    }

    Inventory inventoryFor(ObjectEntry member) {
        Inventory result = new Inventory(inventory.records, member);
        result.map = inventory.map;
        return result;
    }

    void partyMode(ObjectEntry member, int mode) {
        if (member.npc.attackMode == mode || mode < 0 || mode >= CombatAI.MODES.length) {
            return;
        }
        member.npc.attackMode = mode;
        if (simulation != null) {
            simulation.interruptCombat(member, false);
        }
    }

    void dismissCompanion(ObjectEntry member) {
        if (member == null || member == avatar || member.npc == null || !isParty(member) || isDead(member)) {
            return;
        }
        if (scripts != null) {
            scripts.halt(member);
        }
        oppressors.remove(member);
        oppressors.values().removeIf(other -> other == member);
        if (member.npc.guarded) {
            guardMember(avatar);
        }
        leaveParty(member);
        if (simulation != null) {
            simulation.sendHome(member);
        }
    }

    private void leaveParty(ObjectEntry member) {
        if (member != avatar && member.npc != null && isParty(member)) {
            Inventory gear = inventoryFor(member);
            for (ObjectEntry item : member.contents) {
                if (item.shapeIndex == 296 && wornRing(member, item)) {
                    gear.unready(item);
                }
            }
        }
        setFlag(member, 6, false);
    }

    void guardMember(ObjectEntry member) {
        for (ObjectEntry actor : actors.values()) {
            actor.npc.guarded = actor == member;
        }
    }

    List<ObjectEntry> partyMembers() {
        List<ObjectEntry> result = new ArrayList<>();
        if (avatar != null) {
            result.add(avatar);
        }
        actors.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            if (e.getValue() != avatar && isParty(e.getValue()) && !e.getValue().defeated) {
                result.add(e.getValue());
            }
        });
        return result;
    }

    private List<Object> nearby(ObjectEntry center, int shape, int distance, int mask) {
        return center == null ? new ArrayList<>() : nearby(center, x(center), y(center), shape, distance, mask, -359, -359);
    }

    private List<Object> nearby(ObjectEntry center, int tx, int ty, int shape, int distance, int mask, int quality, int frame) {
        if (distance < 0) {
            distance = 24;
        }
        boolean actorsOnly = (mask & 12) != 0 && !(shape > 0 && mask == 4);
        List<Object> result = new ArrayList<>();
        for (ObjectEntry candidate : actorsOnly ? actors.values() : objects) {
            if (candidate.hidden && candidate.npc != null || (mask & 8) != 0 && isDead(candidate)) {
                continue;
            }
            if (candidate.owner == null && candidate.currentChunk != null && (shape < 0 || candidate.shapeIndex == shape)
                    && candidate != center && (quality == -359 || candidate.quality == quality)
                    && (frame == -359 || candidate.frameIndex == frame)
                    && Math.abs(x(candidate) - tx) <= distance && Math.abs(y(candidate) - ty) <= distance) {
                if ((mask & 32) == 0 && (objectFlags(candidate) & 1L) != 0
                        && ((mask & 64) == 0 || candidate != avatar && !isParty(candidate))) {
                    continue;
                }
                result.add(candidate);
            }
        }
        return result;
    }

    private List<Object> coordinates(Object ref) {
        if (ref instanceof List) {
            List<Object> values = list(ref);
            if (values.size() == 4) {
                return values.subList(1, 4);
            }
            if (values.size() >= 2) {
                return values;
            }
        }
        ObjectEntry item = actor(ref);
        return item == null ? List.of() : position(Inventory.outermost(item));
    }

    private static List<Object> position(ObjectEntry o) {
        return o == null ? java.util.Arrays.asList(0, 0, 0) : java.util.Arrays.asList(x(o), y(o), o.tz);
    }

    private List<ObjectEntry> inventoryRoots(Object ref) {
        List<ObjectEntry> roots = new ArrayList<>();
        if (integer(ref) == -357) {
            return partyMembers();
        } else {
            ObjectEntry container = actor(ref);
            if (container != null) {
                roots.add(container);
            }
        }
        return roots;
    }

    boolean hasPartyItem(int shape) {
        return inventory.count(inventoryRoots(-357), shape, -359, -359) > 0;
    }

    private boolean readied(ObjectEntry actor, int slot, int shape, int frame) {
        if (actor != null) {
            for (ObjectEntry item : actor.contents) {
                if (item.inventorySlot == slot && item.shapeIndex == shape && (frame < 0 || item.frameIndex == frame)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean wornRing(ObjectEntry actor, ObjectEntry item) {
        return item.owner == actor && item.frameIndex == 0 && (item.inventorySlot == Equipment.Slot.FINGER.id
                || item.inventorySlot == Equipment.Slot.OTHER_FINGER.id);
    }

    long objectFlags(ObjectEntry object) {
        long value = rawFlags(object);
        if (object.temporary) {
            value |= 1L << 18;
        }
        if (object.npc != null) {
            for (ObjectEntry item : object.contents) {
                if (wornRing(object, item)) {
                    if (item.shapeIndex == 296) {
                        value |= 1L << StatusEffects.INVISIBLE;
                    }
                    if (item.shapeIndex == 297) {
                        value |= 1L << StatusEffects.PROTECTION;
                    }
                }
            }
        }
        return value;
    }

    long rawFlags(ObjectEntry object) {
        return flags.getOrDefault(object, 0L);
    }

    void capture(SaveGame.World world, java.util.BitSet visited) {
        weather.capture(world);
        world.stoppedSeconds = stoppedSeconds;
        world.scriptOffset = scriptOffset;
        world.speechTrack = speechTrack;
        if (cameraActor != null && visited.get(cameraActor.objectId)) {
            world.cameraActor = cameraActor.objectId;
        }
        if (barges != null) {
            world.sailor = SaveGame.id(barges.sailor, visited);
        }
        if (lastCreated != null && visited.get(lastCreated.objectId)) {
            world.lastCreated = lastCreated.objectId;
        }
        timers.forEach((key, value) -> world.timers.add(new long[]{key, value}));
        for (ObjectEntry actor : actors()) {
            SaveGame.ActorState saved = new SaveGame.ActorState();
            saved.object = SaveGame.id(actor, visited);
            saved.spawnEgg = SaveGame.id(actor.npc.spawnEgg, visited);
            if (actor.body != null && visited.get(actor.body.objectId)) {
                saved.body = SaveGame.id(actor.body, visited);
            }
            saved.properties = properties.get(actor).clone();
            saved.effects = effects.snapshot(actor);
            saved.alignment = alignments.get(actor);
            saved.attackMode = actor.npc.attackMode;
            saved.autoAid = actor.npc.autoAid;
            saved.guarded = actor.npc.guarded;
            ObjectEntry other = oppressors.get(actor);
            if (other != null && other.currentChunk != null) {
                saved.oppressor = SaveGame.id(other, visited);
            }
            if (simulation != null) {
                scriptedCombat().capture(actor, saved, visited);
            }
            saved.schedule = schedules.get(actor);
            if (simulation != null) {
                saved.wakeAt = simulation.wakeAt(actor);
            }
            world.actors.add(saved);
        }
    }

    void restore(SaveGame save, Map<ObjectEntry, Long> savedFlags) {
        flags.clear();
        flags.putAll(savedFlags);
        weather.restore(save.world);
        SaveGame.require(Double.isFinite(save.world.stoppedSeconds) && save.world.stoppedSeconds >= 0
                && Double.isFinite(save.world.scriptOffset) && save.world.scriptOffset >= 0, "Invalid time stop");
        stoppedSeconds = save.world.stoppedSeconds;
        scriptOffset = save.world.scriptOffset;
        speechTrack = save.world.speechTrack;
        cameraActor = save.object(save.world.cameraActor);
        lastCreated = save.object(save.world.lastCreated);
        if (barges != null) {
            barges.sailor = save.object(save.world.sailor);
        }
        for (long[] timer : save.world.timers) {
            timers.put((int) timer[0], timer[1]);
        }
        java.util.BitSet seen = new java.util.BitSet();
        for (SaveGame.ActorState saved : save.world.actors) {
            ObjectEntry actor = save.object(saved.object);
            SaveGame.require(actor.npc != null && !seen.get(saved.object) && saved.properties.length == 12, "Invalid actor");
            seen.set(saved.object);
            int[] stats = saved.properties.clone();
            stats[5] = Math.max(0, Math.min(stats[5], stats[6]));
            properties.put(actor, stats);
            effects.restore(actor, saved.effects);
            actor.npc.attackMode = saved.attackMode;
            actor.npc.autoAid = saved.autoAid;
            actor.npc.guarded = saved.guarded;
            if (saved.oppressor != 0) {
                oppressors.put(actor, save.object(saved.oppressor));
            }
            if (simulation != null) {
                scriptedCombat().restore(actor, saved, save);
            }
            if (saved.alignment != null) {
                alignments.put(actor, saved.alignment);
            }
            SaveGame.require(Double.isFinite(saved.wakeAt) && saved.wakeAt >= 0, "Invalid wake time");
            if (simulation != null) {
                simulation.restoreWake(actor, saved.wakeAt);
            }
            if (saved.schedule != null) {
                schedules.put(actor, saved.schedule);
            }
        }
        SaveGame.require(seen.cardinality() == actors.size(), "Incomplete actor data");
        for (ObjectEntry actor : actors.values()) {
            if (!actor.defeated && !actor.npc.dead && isDead(actor)
                    && (actor.npc.generated() || isParty(actor) || actor == avatar)) {
                leaveBody(actor);
            }
        }
    }

}
