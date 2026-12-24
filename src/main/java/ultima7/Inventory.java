package ultima7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;

final class Inventory {

    private static final int LOCKPICKS = 627;
    private static final int GOLD = 644;
    static final int TORCH = 595, LIT_TORCH = 701;
    private static final int MAX_STACK = 127;

    final List<ShapeRecord> records;
    final ObjectEntry holder;
    WorldCollision map;

    Inventory(List<ShapeRecord> records, ObjectEntry holder) {
        this.records = records;
        this.holder = holder;
    }

    ShapeRecord record(ObjectEntry item) {
        return item != null && item.shapeIndex >= 0 && item.shapeIndex < records.size() ? records.get(item.shapeIndex) : null;
    }

    int quantity(ObjectEntry item) {
        ShapeRecord shape = record(item);
        return item == null ? 0 : shape != null && shape.getShapeClass() == ShapeClass.QUANTITY ? Math.max(1, item.quality & 127) : 1;
    }

    int weight(ObjectEntry item) {
        ShapeRecord shape = record(item);
        int weight = shape == null || item.npc != null ? 0 : shape.weight * quantity(item);
        if (item.shapeIndex == GOLD || item.shapeIndex == 842) {
            weight = Math.max(1, weight / 10);
        }
        for (ObjectEntry child : item.contents) {
            weight += weight(child);
        }
        return weight;
    }

    int gold(ObjectEntry member) {
        return count(Collections.singletonList(member), GOLD, -1, -1);
    }

    private boolean stackable(ObjectEntry item) {
        ShapeRecord shape = record(item);
        return shape != null && shape.getShapeClass() == ShapeClass.QUANTITY && item.inventorySlot < 0
                && item.contents.isEmpty() && !item.fixed && !insideLocked(item.owner);
    }

    int poolGold(List<ObjectEntry> party) {
        return pool(party, GOLD, -1);
    }

    int poolReagents(List<ObjectEntry> party) {
        int moved = 0;
        for (int frame = 0; frame < 8; frame++) {
            moved += pool(party, SpellCatalog.REAGENT, frame);
        }
        return moved;
    }

    private int pool(List<ObjectEntry> party, int shape, int frame) {
        List<ObjectEntry> own = new ArrayList<>();
        List<ObjectEntry> donors = new ArrayList<>();
        int available = 0, held = 0;
        long room = (long) capacity(holder) - weight(holder);
        for (ObjectEntry stack : find(party, shape, -1, frame)) {
            if (!stackable(stack)) {
                continue;
            }
            available += quantity(stack);
            if (outermost(stack) == holder) {
                own.add(stack);
                held += quantity(stack);
                room += weight(stack);
            } else {
                donors.add(stack);
            }
        }

        // Weight rounds per stack, so price full stacks and the partial stack separately.
        int target = 0;
        while (target < available) {
            int amount = Math.min(MAX_STACK, available - target);
            while (amount > 0 && weight(create(shape, amount, frame)) > room) {
                amount--;
            }
            if (amount == 0) {
                break;
            }
            room -= weight(create(shape, amount, frame));
            target += amount;
            if (amount < MAX_STACK) {
                break;
            }
        }
        if (target < held) {
            return 0;
        }

        int needed = target - held;
        for (ObjectEntry stack : donors) {
            if (needed == 0) {
                break;
            }
            int amount = quantity(stack);
            if (amount <= needed) {
                own.add(stack);
                needed -= amount;
            } else {
                setQuantity(stack, amount - needed);
                own.add(create(shape, needed, frame));
                break;
            }
        }
        repack(own, target);
        return target - held;
    }

    String combineItems() {
        Map<Integer, List<ObjectEntry>> groups = new LinkedHashMap<>();
        for (ObjectEntry item : find(Collections.singletonList(holder), -1, -1, -1)) {
            if (item.shapeIndex == GOLD || !stackable(item)) {
                continue;
            }
            int key = item.shapeIndex == SpellCatalog.REAGENT ? 1024 + item.frameIndex : item.shapeIndex;
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        groups.values().removeIf(group -> group.size() < 2);
        if (groups.isEmpty()) {
            return "No matching items to combine.";
        }

        long projected = weight(holder);
        for (List<ObjectEntry> stacks : groups.values()) {
            int total = 0;
            for (ObjectEntry stack : stacks) {
                projected -= weight(stack);
                total += quantity(stack);
            }
            for (; total > 0; total -= MAX_STACK) {
                projected += weight(create(stacks.get(0).shapeIndex, Math.min(total, MAX_STACK), 0));
            }
        }
        if (projected > capacity(holder)) {
            return "Too heavy to combine.";
        }
        for (List<ObjectEntry> stacks : groups.values()) {
            repack(stacks, stacks.stream().mapToInt(this::quantity).sum());
        }
        return null;
    }

    private void repack(List<ObjectEntry> stacks, int remaining) {
        for (ObjectEntry stack : stacks) {
            detach(stack);
            if (remaining == 0) {
                continue;
            }
            int amount = Math.min(remaining, MAX_STACK);
            setQuantity(stack, amount);
            stack.owner = holder;
            holder.contents.add(stack);
            remaining -= amount;
        }
    }

    void emptyContainers() {
        for (ObjectEntry item : find(Collections.singletonList(holder), -1, -1, -1)) {
            if (item.owner != holder && !insideLocked(item.owner) && !item.fixed) {
                transfer(item, holder);
            }
        }
    }

    int iconFrame(ObjectEntry item) {
        ShapeRecord shape = record(item);
        if ((item.shapeIndex == GOLD || item.shapeIndex == LOCKPICKS)
                && shape != null && shape.frames != null && shape.frames.length > 0) {
            return Math.min(quantity(item), Math.min(8, shape.frames.length)) - 1;
        }
        return item.frameIndex;
    }

    int capacity(ObjectEntry actor) {
        return actor != null && actor.npc != null ? actor.npc.properties[0] * 20 : Integer.MAX_VALUE;
    }

    boolean movable(ObjectEntry item) {
        return movable(item, record(item));
    }

    static boolean movable(ObjectEntry item, ShapeRecord shape) {
        return item != null && !item.fixed && item.npc == null && item.egg == null && shape != null
                && shape.weight > 0 && !shape.isNpc() && shape.getShapeClass() != ShapeClass.HATCHABLE;
    }

    boolean canGrab(ObjectEntry item, WorldCollision collision) {
        return movable(item) && collision.canReach(holder, item) && weight(item) <= capacity(holder);
    }

    boolean container(ObjectEntry item) {
        ShapeRecord info = record(item);
        return item != null && item.npc == null && info != null && (item.corpse || info.getShapeClass() == ShapeClass.CONTAINER);
    }

    ObjectEntry matchingKey(List<ObjectEntry> party, int quality) {
        for (ObjectEntry key : find(party, 641, quality, -1)) {
            if (key.quality == quality && !insideLocked(key.owner)) {
                return key;
            }
        }
        return null;
    }

    boolean locked(ObjectEntry container) {
        return container != null && (container.shapeIndex == 522 || container.shapeIndex == 798);
    }

    boolean insideLocked(ObjectEntry item) {
        for (ObjectEntry owner = item; owner != null; owner = owner.owner) {
            if (locked(owner)) {
                return true;
            }
        }
        return false;
    }

    String store(ObjectEntry item, ObjectEntry destination) {
        String error = storageError(item, destination);
        if (error != null) {
            return error;
        }
        return transfer(item, destination) ? null : "Too heavy to carry.";
    }

    String storageError(ObjectEntry item, ObjectEntry destination) {
        if (destination != holder && !container(destination)) {
            return "That is not a container.";
        }
        if (insideLocked(destination) || item != null && insideLocked(item.owner)) {
            return "That container is locked or sealed.";
        }
        if (!movable(item)) {
            return "That cannot be moved.";
        }
        for (ObjectEntry owner = destination; owner != null; owner = owner.owner) {
            if (owner == item) {
                return "A container cannot be put inside itself.";
            }
        }
        if (item.owner != null && !containsIdentity(item.owner.contents, item)
                || item.owner == null && (item.currentChunk == null || !containsIdentity(item.currentChunk.objects, item))) {
            return "That item is no longer available.";
        }
        ShapeRecord info = record(destination);
        if (destination != holder && info.volume > 0 && item.owner != destination) {
            long used = record(item).volume;
            for (ObjectEntry child : destination.contents) {
                used += record(child) == null ? 0 : record(child).volume;
            }
            if (used > info.volume) {
                return "There is not enough room in that container.";
            }
        }
        ObjectEntry outer = outermost(destination);
        return outer != outermost(item) && (long) weight(outer) + weight(item) > capacity(outer)
                ? "Too heavy to carry." : null;
    }

    // Only merge stacks of the incoming item. Looting must not reorganize other possessions.
    String take(ObjectEntry item) {
        String error = store(item, holder);
        if (error != null || !stackable(item)) {
            return error;
        }
        int remaining = quantity(item);
        for (ObjectEntry stack : find(List.of(holder), item.shapeIndex, -1, -1)) {
            if (stack == item || !stackable(stack)
                    || item.shapeIndex == SpellCatalog.REAGENT && stack.frameIndex != item.frameIndex) {
                continue;
            }
            int add = Math.min(remaining, MAX_STACK - quantity(stack));
            if (add <= 0) {
                continue;
            }
            setQuantity(stack, quantity(stack) + add);
            remaining -= add;
            setQuantity(item, remaining);
            if (remaining == 0) {
                break;
            }
        }
        return null;
    }

    int takeAll(ObjectEntry container, List<ObjectEntry> recipients) {
        if (locked(container) || insideLocked(container.owner)) {
            return 0;
        }
        int moved = 0;
        List<ObjectEntry> loot = new ArrayList<>(container.contents);
        loot.sort(java.util.Comparator.comparingInt(this::weight).reversed());
        for (ObjectEntry item : loot) {
            Inventory best = null;
            int space = -1;
            for (ObjectEntry recipient : recipients) {
                Inventory candidate = new Inventory(records, recipient);
                int free = capacity(recipient) - weight(recipient);
                if (free > space && candidate.storageError(item, recipient) == null) {
                    best = candidate;
                    space = free;
                }
            }
            if (best != null && best.take(item) == null) {
                moved++;
            }
        }
        return moved;
    }

    List<ObjectEntry> visible(ObjectEntry root) {
        List<ObjectEntry> items = find(List.of(root), -1, -1, -1);
        items.removeIf(item -> insideLocked(item.owner));
        return items;
    }

    boolean accessible(ObjectEntry item, ObjectEntry openContainer) {
        if (item == null) {
            return false;
        }
        for (ObjectEntry owner = item; owner != null; owner = owner.owner) {
            if (owner == holder || owner == openContainer) {
                return true;
            }
        }
        return false;
    }

    String pickup(ObjectEntry item) {
        if (!movable(item) || item.owner != null || item.currentChunk == null
                || !containsIdentity(item.currentChunk.objects, item)) {
            return "That cannot be picked up.";
        }
        if (!transfer(item, holder)) {
            return "Too heavy to carry.";
        }
        return null;
    }

    boolean transfer(ObjectEntry item, ObjectEntry destination) {
        if (item == null || destination == null || item == destination) {
            return false;
        }
        for (ObjectEntry owner = destination; owner != null; owner = owner.owner) {
            if (owner == item) {
                return false;
            }
        }
        ObjectEntry outer = outermost(destination);
        if (outer != outermost(item) && (long) weight(outer) + weight(item) > capacity(outer)) {
            return false;
        }
        if (map != null) {
            map.itemLeaving(item, -1, -1, -1);
        }
        detach(item);
        item.owner = destination;
        item.inventorySlot = -1;
        destination.contents.add(item);
        return true;
    }

    static ObjectEntry outermost(ObjectEntry item) {
        while (item.owner != null) {
            item = item.owner;
        }
        return item;
    }

    static void detach(ObjectEntry item) {
        if (item.owner != null) {
            changeSlot(item, -1);
            item.owner.contents.removeIf(existing -> existing == item);
        }
        if (item.currentChunk != null) {
            item.currentChunk.objects.removeIf(existing -> existing == item);
        }
        item.owner = null;
        item.currentChunk = null;
        item.inventorySlot = -1;
        item.temporary = false; // Picked-up items no longer expire with the encounter.
    }

    boolean setQuantity(ObjectEntry item, int quantity) {
        ShapeRecord shape = record(item);
        if (shape == null || shape.getShapeClass() != ShapeClass.QUANTITY || quantity < 0 || quantity > MAX_STACK) {
            return false;
        }
        if (quantity == 0) {
            detach(item);
        } else {
            item.quality = item.quality & 128 | quantity;
            item.frameIndex = iconFrame(item);
        }
        return true;
    }

    List<ObjectEntry> find(List<ObjectEntry> containers, int shape, int quality, int frame) {
        List<ObjectEntry> result = new ArrayList<>();
        Set<ObjectEntry> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ObjectEntry container : containers) {
            if (container != null) {
                collect(container, shape, quality, frame, result, visited);
            }
        }
        return result;
    }

    private void collect(ObjectEntry container, int shape, int quality, int frame, List<ObjectEntry> result, Set<ObjectEntry> visited) {
        for (ObjectEntry child : container.contents) {
            if (visited.add(child)) {
                if (matches(child, shape, quality, frame)) {
                    result.add(child);
                }
                collect(child, shape, quality, frame, result, visited);
            }
        }
    }

    boolean matches(ObjectEntry item, int shape, int quality, int frame) {
        ShapeRecord info = record(item);
        return (shape < 0 || item.shapeIndex == shape) && (frame < 0 || item.frameIndex == frame)
                && (quality < 0 || info != null && info.getShapeClass() == ShapeClass.QUANTITY || item.quality == quality);
    }

    int count(List<ObjectEntry> roots, int shape, int quality, int frame) {
        int total = 0;
        for (ObjectEntry item : find(roots, shape, quality, frame)) {
            total += quantity(item);
        }
        return total;
    }

    boolean remove(List<ObjectEntry> roots, int quantity, int shape, int quality, int frame) {
        if (quantity < 0 || count(roots, shape, quality, frame) < quantity) {
            return false;
        }
        for (ObjectEntry item : find(roots, shape, quality, frame)) {
            int take = Math.min(quantity, quantity(item));
            if (take == quantity(item)) {
                detach(item);
            } else {
                setQuantity(item, quantity(item) - take);
            }
            quantity -= take;
            if (quantity == 0) {
                break;
            }
        }
        return true;
    }

    ObjectEntry create(int shape, int quality, int frame) {
        if (shape < 0 || shape >= records.size() || records.get(shape) == null) {
            return null;
        }
        ObjectEntry item = new ObjectEntry();
        item.shapeIndex = shape;
        if (shape == Spellbook.SHAPE) {
            item.spellbook = new Spellbook();
        }
        item.quality = Math.max(0, quality);
        item.frameIndex = Math.max(0, frame);
        return item;
    }

    List<Object> addParty(List<ObjectEntry> members, int count, int shape, int quality, int frame) {
        if (count <= 0 || count > 10000) {
            return List.of();
        }
        List<ObjectEntry> order = new ArrayList<>();
        List<Object> recipients = new ArrayList<>();
        for (ObjectEntry member : members) {
            int room = capacity(member) - weight(member);
            int before = count;
            while (count > 0 && room >= 0) {
                ObjectEntry item = create(shape, quality, frame);
                if (item == null) {
                    return List.of();
                }
                int units = 1;
                if (record(item).getShapeClass() == ShapeClass.QUANTITY) {
                    units = Math.min(count, MAX_STACK);
                    setQuantity(item, units);
                    while (units > 1 && weight(item) > room) {
                        setQuantity(item, --units);
                    }
                }
                if (weight(item) > room) {
                    break;
                }
                room -= weight(item);
                item.owner = member;
                order.add(item);
                count -= units;
            }
            if (before != count) {
                recipients.add(member);
            }
            if (count == 0) {
                for (ObjectEntry item : order) {
                    item.owner.contents.add(item);
                }
                return recipients;
            }
        }
        return List.of();
    }

    boolean add(ObjectEntry destination, int count, int shape, int quality, int frame) {
        return add(destination, count, shape, quality, frame, true);
    }

    void addLoot(ObjectEntry destination, int count, int shape, int quality, int frame) {
        add(destination, count, shape, quality, frame, false);
    }

    private boolean add(ObjectEntry destination, int count, int shape, int quality, int frame, boolean checkWeight) {
        if (destination == null || count < 0 || count > 10000) {
            return false;
        }
        List<ObjectEntry> created = new ArrayList<>();
        while (count > 0) {
            ObjectEntry item = create(shape, quality, frame);
            if (item == null) {
                return false;
            }
            int quantity = record(item).getShapeClass() == ShapeClass.QUANTITY ? Math.min(MAX_STACK, count) : 1;
            if (record(item).getShapeClass() == ShapeClass.QUANTITY) {
                setQuantity(item, quantity);
            }
            created.add(item);
            count -= quantity;
        }
        ObjectEntry outer = outermost(destination);
        long weight = weight(outer);
        for (ObjectEntry item : created) {
            weight += weight(item);
        }
        if (checkWeight && weight > capacity(outer)) {
            return false;
        }
        for (ObjectEntry item : created) {
            item.owner = destination;
            destination.contents.add(item);
        }
        return true;
    }

    boolean carried(ObjectEntry item) {
        return item != null && item != holder && item.owner != null && outermost(item) == holder;
    }

    boolean readied(ObjectEntry item) {
        return item != null && item.owner == holder && item.inventorySlot >= 0;
    }

    int armorProtection() {
        int total = 0;
        for (ObjectEntry item : holder.contents) {
            if (!readied(item)) {
                continue;
            }
            Equipment.Slot slot = Equipment.Slot.of(item.inventorySlot);
            if (slot == null) {
                continue;
            }
            switch (slot) {
                case BACKPACK:
                case QUIVER:
                case BACK_WEAPON:
                case BACK_SHIELD:
                case USECODE:
                    continue;
                default:
                    ShapeRecord info = record(item);
                    if (info != null) {
                        total += Math.max(0, info.armor);
                    }
            }
        }
        return total;
    }

    static boolean isTorch(ObjectEntry item) {
        return item != null && (item.shapeIndex == TORCH || item.shapeIndex == LIT_TORCH);
    }

    static boolean inHand(ObjectEntry item) {
        return item.inventorySlot == Equipment.Slot.HAND.id || item.inventorySlot == Equipment.Slot.OTHER_HAND.id;
    }

    // Keep the book readied when a one-handed weapon and a spare hand allow it.
    // Keep a usable readied weapon. Choose a replacement when range or ammunition demands it.
    private ObjectEntry combatWeapon(int distance, boolean rangedOnly) {
        ObjectEntry best = null;
        int score = Integer.MIN_VALUE;
        boolean offhandBusy = false;
        for (ObjectEntry item : holder.contents) {
            if (item.inventorySlot == Equipment.Slot.OTHER_HAND.id) {
                offhandBusy = true;
            }
            if (item.inventorySlot == Equipment.Slot.HAND.id && (item.spellbook != null || isTorch(item))) {
                return null;
            }
        }
        for (ObjectEntry item : visible(holder)) {
            ShapeRecord w = record(item);
            boolean held = readied(item) && item.inventorySlot == Equipment.Slot.HAND.id;
            if (w == null || w.damage < 0 || item.fixed || w.readySpell || item.shapeIndex == 702
                    || item.shapeIndex == 704 || !held && (w.explodes || w.readyType == 18 && offhandBusy
                    || !Equipment.slots(item, w).contains(Equipment.Slot.HAND))) {
                continue;
            }
            // Don't throw a carried melee weapon away or use up a wand without a player choice.
            if (!held && (w.ammo == -2 || w.weaponUse != 3 && w.weaponUse != 0 && !w.returns)) {
                continue;
            }
            RangedAttack shot = RangedAttack.select(this, holder, item, w, holder.npc.properties[0],
                    holder.npc.properties[4], distance);
            if (w.weaponUse == 3 && shot == null || rangedOnly && (shot == null || shot.range < distance)) {
                continue;
            }
            if (held && (shot != null && distance > 1 || shot == null && distance <= Math.max(2, w.weaponRange))) {
                return item;
            }
            int value = w.damage + w.weaponBonus + (held ? 4 : 0);
            if (distance > 2 && shot != null && shot.range >= distance) {
                value += 256;
            }
            if (distance == 1 && shot == null) {
                value += 256;
            }
            if (value > score) {
                score = value;
                best = item;
            }
        }
        return best;
    }

    boolean hasRangedOption(int distance) {
        return combatWeapon(distance, true) != null;
    }

    void prepareCombat(int distance, boolean deck) {
        ObjectEntry weapon = combatWeapon(distance, deck && distance > 1);
        if (weapon == null) {
            return;
        }
        if (!readied(weapon) || weapon.inventorySlot != Equipment.Slot.HAND.id) {
            if (ready(weapon, Equipment.Slot.HAND) != null) {
                return;
            }
        }
        RangedAttack shot = RangedAttack.select(this, holder, weapon, record(weapon),
                holder.npc.properties[0], holder.npc.properties[4], distance);
        if (shot != null) {
            shot.readyAmmo();
        }
    }

    void readyFallback(ObjectEntry book) {
        ObjectEntry weapon = null, offhand = null;
        int score = -1;
        for (ObjectEntry item : visible(holder)) {
            ShapeRecord info = record(item);
            if (item.owner == holder && item.inventorySlot == Equipment.Slot.OTHER_HAND.id) {
                offhand = item;
            }
            if (info == null || info.damage < 0 || item.fixed || !Equipment.slots(item, info).contains(Equipment.Slot.HAND)) {
                continue;
            }
            if (info.weaponUse == 3 && RangedAttack.select(this, holder, item, info, 0, 0, 1) == null) {
                continue;
            }
            if (item.owner == holder && item.inventorySlot == Equipment.Slot.HAND.id) {
                return;
            }
            int value = info.damage + info.weaponBonus;
            if (value > score) {
                score = value;
                weapon = item;
            }
        }
        if (weapon == null) {
            return;
        }
        boolean keep = record(weapon).readyType != 18 && (offhand == null || offhand == weapon);
        if (ready(weapon, Equipment.Slot.HAND) == null && keep) {
            ready(book, Equipment.Slot.OTHER_HAND);
        }
    }

    String readyTorch(ObjectEntry item) {
        if (!carried(item) || insideLocked(item.owner)) {
            return "That torch is inaccessible.";
        }
        if (readied(item) && inHand(item)) {
            return null;
        }
        int occupied = 0;
        for (ObjectEntry other : holder.contents) {
            occupied |= Equipment.occupied(other, record(other));
        }
        for (Equipment.Slot slot : new Equipment.Slot[]{Equipment.Slot.OTHER_HAND, Equipment.Slot.HAND}) {
            if ((occupied & (1 << slot.id)) == 0) {
                return ready(item, slot);
            }
        }
        return "Free a hand to light the torch.";
    }

    private static void changeSlot(ObjectEntry item, int slot) {
        boolean wasReady = item.inventorySlot >= 0;
        item.inventorySlot = slot;
        if (wasReady != (slot >= 0) && item.owner != null && item.owner.equipmentChanged != null) {
            item.owner.equipmentChanged.accept(item, slot >= 0);
        }
    }

    String ready(ObjectEntry item, Equipment.Slot slot) {
        if (!carried(item)) {
            return "This item is no longer carried.";
        }
        ShapeRecord info = record(item);
        if (!Equipment.slots(item, info).contains(slot)) {
            return "This item cannot be readied there.";
        }
        if (readied(item) && item.inventorySlot == slot.id) {
            return null;
        }
        int mask = Equipment.occupied(item, info, slot);
        // Validate before changing ownership or clearing any existing slots.
        for (ObjectEntry old : holder.contents) {
            if (old != item && (Equipment.occupied(old, record(old)) & mask) != 0) {
                changeSlot(old, -1);
            }
        }
        if (item.owner != holder) {
            item.owner.contents.removeIf(existing -> existing == item);
            holder.contents.add(item);
            item.owner = holder;
        }
        changeSlot(item, slot.id);
        return null;
    }

    String unready(ObjectEntry item) {
        if (!carried(item)) {
            return "This item is no longer carried.";
        }
        changeSlot(item, -1);
        return null;
    }

    String dropNear(ObjectEntry item, WorldCollision collision, ObjectEntry center) {
        if (center == null || center.currentChunk == null) {
            return "No nearby ground.";
        }
        int x = ActorMotion.x(center), y = ActorMotion.y(center), lift = center.tz;
        for (int pass = 0; pass < 2; pass++) {
            for (int radius = 1; radius <= 2; radius++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) {
                            continue;
                        }
                        int destination = collision.findItemDropLift(item, x + dx, y + dy, lift);
                        if (destination >= 0 && (pass == 1 || destination == lift)
                                && collision.stableSurface(x + dx, y + dy, destination)
                                && collision.canPlace(center, item, x + dx, y + dy, destination)) {
                            return drop(item, collision, x + dx, y + dy, lift);
                        }
                    }
                }
            }
        }
        return "There is no room nearby to drop that.";
    }

    String drop(ObjectEntry item, WorldCollision collision, int x, int y, int lift) {
        if (!carried(item)) {
            return "This item is no longer carried.";
        }
        return place(item, collision, x, y, lift, false);
    }

    String moveOnMap(ObjectEntry item, WorldCollision collision, int x, int y, int lift) {
        if (!canGrab(item, collision) || !containsIdentity(item.currentChunk.objects, item)) {
            return "That cannot be moved.";
        }
        return place(item, collision, x, y, lift, true);
    }

    String stackCrate(ObjectEntry item, ObjectEntry base, WorldCollision collision) {
        if (item == base || base.currentChunk == null || base.owner != null
                || !(carried(item) || canGrab(item, collision) && containsIdentity(item.currentChunk.objects, item))) {
            return "That crate cannot be moved there.";
        }
        ShapeRecord shape = record(base);
        if (shape.get3dXtiles(item.frameIndex) != shape.get3dXtiles(base.frameIndex)
                || shape.get3dYtiles(item.frameIndex) != shape.get3dYtiles(base.frameIndex)) {
            return "The crates must face the same way to stack.";
        }
        int x = ActorMotion.x(base), y = ActorMotion.y(base);
        int top = base.tz + shape.get3dHeight();
        if (top > holder.tz + 4 || !collision.canPlace(holder, item, x, y, top)) {
            return "The top of that crate is out of reach.";
        }
        if (collision.findItemDropLift(item, x, y, top, top) != top) {
            return "There is no room on top of that crate.";
        }
        placeAtLift(item, collision, x, y, top);
        return null;
    }

    void landProjectile(ObjectEntry item, WorldCollision collision, int x, int y, int lift) {
        for (int radius = 0; radius <= 1; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    if (x + dx >= 0 && y + dy >= 0
                            && place(item, collision, x + dx, y + dy, lift, false) == null) {
                        return;
                    }
                }
            }
        }
    }

    private String place(ObjectEntry item, WorldCollision collision, int x, int y, int lift, boolean checkReach) {
        int destinationLift = collision.findItemDropLift(item, x, y, lift);
        if (destinationLift < 0) {
            return "There is no room to drop that here.";
        }
        if (checkReach && !collision.canPlace(holder, item, x, y, destinationLift)) {
            return "That spot is out of reach.";
        }
        placeAtLift(item, collision, x, y, destinationLift);
        return null;
    }

    private void placeAtLift(ObjectEntry item, WorldCollision collision, int x, int y, int destinationLift) {
        GameData.Chunk chunk = collision.chunkAt(x / 16, y / 16);
        collision.itemLeaving(item, x, y, destinationLift);
        detach(item);
        item.tx = x % 16;
        item.ty = y % 16;
        item.tz = destinationLift;
        item.currentChunk = chunk;
        item.frame = record(item).frames == null ? null : record(item).frame(item.frameIndex);
        item.flat = record(item).get3dHeight() == 0;
        chunk.objects.add(item);
        collision.itemPlaced(item);
    }

    private static boolean containsIdentity(List<ObjectEntry> items, ObjectEntry item) {
        for (ObjectEntry existing : items) {
            if (existing == item) {
                return true;
            }
        }
        return false;
    }
}
