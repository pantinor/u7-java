package ultima7;

import java.util.List;
import ultima7.GameData.ObjectEntry;

final class SpellCasting {

    final Inventory inventory;
    final UsecodeWorld world;
    final UsecodeScheduler scripts;
    final ObjectEntry book;

    SpellCasting(Inventory inventory, UsecodeWorld world, UsecodeScheduler scripts, ObjectEntry book) {
        this.inventory = inventory;
        this.world = world;
        this.scripts = scripts;
        this.book = book;
    }

    static int level(int experience) {
        return 32 - Integer.numberOfLeadingZeros(Math.max(1, experience / 50));
    }

    static ObjectEntry firstBook(Inventory inventory, List<ObjectEntry> party) {
        for (ObjectEntry item : inventory.find(party, Spellbook.SHAPE, -1, -1)) {
            if (item.spellbook != null && !inventory.insideLocked(item.owner)) {
                return item;
            }
        }
        return null;
    }

    private List<ObjectEntry> ingredients(ObjectEntry owner) {
        List<ObjectEntry> stacks = inventory.find(List.of(owner), SpellCatalog.REAGENT, -1, -1);
        stacks.removeIf(item -> item.frameIndex < 0 || item.frameIndex >= 8 || inventory.insideLocked(item.owner));
        return stacks;
    }

    int[] counts(ObjectEntry owner) {
        int[] amounts = new int[8];
        for (ObjectEntry item : ingredients(owner)) {
            amounts[item.frameIndex] += inventory.quantity(item);
        }
        return amounts;
    }

    static int mixes(int spell, int[] amounts) {
        int result = Integer.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            if ((SpellCatalog.RECIPES[spell] & (1 << i)) != 0) {
                result = Math.min(result, amounts[i]);
            }
        }
        return result;
    }

    String blocked(int spell, int[] amounts) {
        if (book.spellbook == null || !book.spellbook.knows(spell)) {
            return "Not learned in this book.";
        }
        if (SpellCatalog.description(spell) == null || !scripts.hasSpell(spell)) {
            return "Casting not yet supported.";
        }
        ObjectEntry caster = inventory.holder;
        if (world.cannotAct(caster, false) || world.health(caster) <= 0 || scripts.controls(caster)) {
            return "Caster is unable to act.";
        }
        int[] stats = world.actorProperties(caster);
        if (level(stats[8]) < spell / 8) {
            return "Requires level " + (spell / 8) + ".";
        }
        if (stats[5] < spell / 8) {
            return "Not enough mana.";
        }
        if (mixes(spell, amounts) == 0) {
            return "Missing reagents.";
        }
        return null;
    }

    String cast(int spell, ObjectEntry target) {
        ObjectEntry caster = inventory.holder;
        List<ObjectEntry> party = world.partyMembers();
        if (inventory.insideLocked(book.owner) || inventory.find(party, Spellbook.SHAPE, -1, -1)
                .stream().noneMatch(item -> item == book)) {
            return "Spellbook is no longer accessible.";
        }
        String reason = blocked(spell, counts(caster));
        if (reason != null) {
            return reason;
        }
        if (SpellCatalog.targeted(spell) && (target == null || party.stream().noneMatch(m -> m == target)
                || world.isDead(target))) {
            return "Choose a living party member.";
        }

        String error = scripts.castSpell(spell, caster, target);
        if (error != null) {
            return error;
        }
        world.spendMana(caster, spell / 8);
        int remaining = SpellCatalog.RECIPES[spell];
        for (ObjectEntry stack : ingredients(caster)) {
            int bit = 1 << stack.frameIndex;
            if ((remaining & bit) != 0) {
                inventory.setQuantity(stack, inventory.quantity(stack) - 1);
                remaining &= ~bit;
            }
        }
        return null;
    }
}
