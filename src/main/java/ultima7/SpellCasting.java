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

    static List<ObjectEntry> books(Inventory inventory, List<ObjectEntry> party) {
        List<ObjectEntry> books = inventory.find(party, Spellbook.SHAPE, -1, -1);
        books.removeIf(item -> item.spellbook == null || inventory.insideLocked(item.owner));
        return books;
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
        if (!SpellCatalog.supported(spell) || !scripts.hasSpell(spell)) {
            return "Casting not yet supported.";
        }
        ObjectEntry caster = inventory.holder;
        if (world.cannotAct(caster, false) || world.health(caster) <= 0 || scripts.controls(caster)) {
            return "Caster is unable to act.";
        }
        int[] stats = world.actorProperties(caster);
        if (Progression.level(stats[8]) < spell / 8) {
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

    boolean readyForCombat() {
        int spell = book.spellbook.combatSpell();
        // Original BG spell scripts fizzle during a magic storm.
        return spell >= 0 && world.weather.type() != 3 && blocked(spell, counts(inventory.holder)) == null;
    }

    boolean usefulAgainst(ObjectEntry target) {
        long flags = world.objectFlags(target);
        switch (book.spellbook.combatSpell()) {
            case SpellCatalog.PARALYZE: return (flags & (1L << StatusEffects.PARALYSIS)) == 0;
            case SpellCatalog.POISON: return (flags & (1L << StatusEffects.POISON)) == 0;
            case SpellCatalog.SLEEP: return !world.asleep(target);
            default: return true;
        }
    }

    String offensiveTarget(ObjectEntry target) {
        ObjectEntry caster = inventory.holder;
        if (!world.spellEnemy(caster, target)) return "Choose a hostile opponent.";
        if (CombatAI.distance(caster, target) > SpellCatalog.COMBAT_RANGE) return "Opponent is out of range.";
        return scripts.spellSight(caster, target) ? null : "Line of sight is blocked.";
    }

    List<ObjectEntry> opponents() {
        List<ObjectEntry> result = world.actors();
        result.removeIf(actor -> offensiveTarget(actor) != null);
        result.sort(java.util.Comparator.comparingInt(actor -> CombatAI.distance(inventory.holder, actor)));
        return result;
    }

    String cast(int spell, ObjectEntry target) {
        return cast(spell, target, false);
    }

    String autoCast(ObjectEntry target) {
        return cast(book.spellbook.combatSpell(), target, true);
    }

    private String cast(int spell, ObjectEntry target, boolean automatic) {
        ObjectEntry caster = inventory.holder;
        List<ObjectEntry> party = world.partyMembers();
        if (books(inventory, party).stream().noneMatch(item -> item == book)) {
            return "Spellbook is no longer accessible.";
        }
        String reason = blocked(spell, counts(caster));
        if (reason != null) {
            return reason;
        }
        if (SpellCatalog.offensive(spell)) {
            String invalid = offensiveTarget(target);
            if (invalid != null) return invalid;
        } else if (spell == SpellCatalog.RESURRECT) {
            if (world.deadPartyNear(caster).stream().noneMatch(actor -> actor == target)) {
                return "Choose a nearby fallen companion.";
            }
        } else if (SpellCatalog.targeted(spell) && (target == null || party.stream().noneMatch(m -> m == target)
                || world.isDead(target))) {
            return "Choose a living party member.";
        }

        String error = scripts.castSpell(spell, caster, spell == SpellCatalog.RESURRECT ? target.body : target, automatic);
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
