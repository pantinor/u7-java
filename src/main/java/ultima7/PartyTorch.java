package ultima7;

import java.util.BitSet;
import java.util.List;
import ultima7.Equipment.Slot;
import ultima7.GameData.ObjectEntry;

/** Temporary hand assignment for the party light. Fuel is owned by the original torch script. */
final class PartyTorch {
    private final UsecodeWorld world;
    private final UsecodeScheduler scripts;
    private ObjectEntry bearer, light, displaced;

    PartyTorch(UsecodeWorld world, UsecodeScheduler scripts) {
        this.world = world;
        this.scripts = scripts;
    }

    boolean active() {
        return light != null;
    }

    int remaining() {
        int count = 0;
        for (ObjectEntry member : world.partyMembers()) {
            for (ObjectEntry item : world.inventoryFor(member).visible(member)) {
                if (Inventory.isTorch(item) && item.quality != 255) count++;
            }
        }
        return count;
    }

    String toggle() {
        if (light != null) return stop();
        for (ObjectEntry member : world.partyMembers()) {
            for (ObjectEntry item : member.contents) {
                if (item.shapeIndex == Inventory.LIT_TORCH && Inventory.inHand(item)) {
                    return scripts.useTorch(world.inventoryFor(member), item);
                }
            }
        }
        return start(null);
    }

    String use(ObjectEntry item) {
        if (item == light) return stop();
        if (light != null || item.shapeIndex == Inventory.LIT_TORCH) {
            return scripts.useTorch(world.inventoryFor(Inventory.outermost(item)), item);
        }
        return start(item);
    }

    private String start(ObjectEntry selected) {
        List<ObjectEntry> party = world.partyMembers();
        ObjectEntry torch = selected;
        if (torch == null) {
            for (ObjectEntry member : party) {
                for (ObjectEntry item : world.inventoryFor(member).visible(member)) {
                    if (item.shapeIndex == Inventory.TORCH && item.quality != 255) {
                        torch = item;
                        break;
                    }
                }
                if (torch != null) break;
            }
        }
        if (torch == null || torch.quality == 255) return "No usable torches.";
        ObjectEntry owner = Inventory.outermost(torch);
        Inventory best = null;
        Slot slot = null;
        int score = Integer.MAX_VALUE;
        for (ObjectEntry member : party) {
            if (world.cannotAct(member, false) || selected != null && owner != member) continue;
            Inventory inv = world.inventoryFor(member);
            if (owner != member && inv.storageError(torch, member) != null) continue;
            for (Slot hand : new Slot[]{Slot.OTHER_HAND, Slot.HAND}) {
                ObjectEntry old = occupant(inv, hand);
                if (old != null && old != torch && (hand == Slot.HAND || old.inventorySlot != hand.id)) continue;
                int cost = old == torch ? -1 : (old != null ? 4 : hand == Slot.HAND ? 2 : 0) + (owner == member ? 0 : 1);
                if (cost < score) {
                    best = inv;
                    slot = hand;
                    score = cost;
                }
            }
        }
        if (best == null) return "No available hand. Put away a two-handed weapon first.";
        if (owner != best.holder && !best.transfer(torch, best.holder)) return "Too heavy to carry.";
        ObjectEntry previous = occupant(best, slot);
        String error = best.ready(torch, slot);
        if (error != null) return error;
        bearer = best.holder;
        light = torch;
        displaced = previous == torch ? null : previous;
        String result = scripts.useTorch(best, torch);
        if (torch.shapeIndex != Inventory.LIT_TORCH) restoreHand();
        return result;
    }

    private ObjectEntry occupant(Inventory inv, Slot hand) {
        for (ObjectEntry item : inv.holder.contents) {
            if ((Equipment.occupied(item, inv.record(item)) & (1 << hand.id)) != 0) return item;
        }
        return null;
    }

    private String stop() {
        String message = "Torch extinguished.";
        if (light.owner == bearer && light.shapeIndex == Inventory.LIT_TORCH) {
            message = scripts.useTorch(world.inventoryFor(bearer), light);
        }
        restoreHand();
        return message;
    }

    private void restoreHand() {
        Inventory inv = world.inventoryFor(bearer);
        if (light.owner == bearer && Inventory.inHand(light)) inv.unready(light);
        if (displaced != null && displaced.owner == bearer && !inv.readied(displaced)
                && occupant(inv, Slot.OTHER_HAND) == null) inv.ready(displaced, Slot.OTHER_HAND);
        light = displaced = bearer = null;
    }

    String burnedOut(ObjectEntry torch, WorldCollision map) {
        boolean replace = torch == light && torch.owner == bearer && Inventory.inHand(torch);
        if (torch == light) restoreHand();
        ObjectEntry owner = Inventory.outermost(torch);
        if (owner.npc == null || owner != world.actor(-356) && !world.isParty(owner)) return null;
        Inventory inv = world.inventoryFor(owner);
        if (inv.insideLocked(torch.owner)) return null;
        inv.unready(torch);
        boolean dropped = inv.dropNear(torch, map, owner) == null;
        String result = dropped ? "Spent torch dropped." : "No room to drop the spent torch.";
        return replace ? result + " " + start(null) : result;
    }

    void update() {
        if (light != null && (light.owner != bearer || !Inventory.inHand(light) || world.isDead(bearer)
                || bearer != world.actor(-356) && !world.isParty(bearer) || light.shapeIndex != Inventory.LIT_TORCH)) {
            restoreHand();
        }
    }

    void capture(SaveGame.Scripts saved, BitSet visited) {
        if (light != null && light.owner == bearer && Inventory.inHand(light)) {
            saved.torch = SaveGame.id(light, visited);
            if (displaced != null && displaced.owner == bearer) saved.displaced = SaveGame.id(displaced, visited);
        }
    }

    void restore(SaveGame save) {
        light = save.object(save.scripts.torch);
        if (light != null) {
            bearer = light.owner;
            SaveGame.require(bearer != null && bearer.npc != null && Inventory.isTorch(light), "Invalid torch bearer");
            displaced = save.object(save.scripts.displaced);
        }
    }
}
