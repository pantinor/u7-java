package ultima7;

final class SpellCatalog {

    static final int REAGENT = 842;
    static final int BASE = 0x640;
    static final String[] INGREDIENTS = {"Black Pearl", "Blood Moss", "Nightshade", "Mandrake Root",
        "Garlic", "Ginseng", "Spider Silk", "Sulfurous Ash"};
    static final String[] CIRCLES = {"Linear", "First", "Second", "Third", "Fourth", "Fifth", "Sixth", "Seventh", "Eighth"};
    static final String[] NAMES = {
        "Awaken", "Weather", "Douse", "Fireworks", "Glimmer", "Help", "Ignite", "Thunder",
        "Create Food", "Cure", "Detect Trap", "Great Douse", "Great Ignite", "Light", "Locate", "Mass Awaken",
        "Destroy Trap", "Enchant", "Fire Blast", "Great Light", "Mass Cure", "Protection", "Telekinesis", "Wizard Eye",
        "Curse", "Heal", "Swarm", "Protect All", "Paralyze", "Peer", "Poison", "Sleep",
        "Conjure", "Lightning", "Mark", "Mass Curse", "Recall", "Reveal", "Seance", "Unlock Magic",
        "Charm", "Dance", "Dispel Field", "Explosion", "Great Heal", "Invisibility", "Fire Field", "Mass Sleep",
        "Cause Fear", "Clone", "Fire Ring", "Flame Strike", "Magic Storm", "Poison Field", "Sleep Field", "Tremor",
        "Create Gold", "Death Bolt", "Delayed Blast", "Energy Field", "Energy Mist", "Mass Charm", "Mass Might", "Restoration",
        "Armageddon", "Death Vortex", "Mass Death", "Invisibility All", "Resurrect", "Summon", "Swordstrike", "Time Stop"
    };

    static final int[] RECIPES = {
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x38, 0x30, 0x44, 0x50, 0xc0, 0x80, 0x04, 0x30,
        0x82, 0x09, 0x81, 0x88, 0x38, 0xb0, 0x0b, 0xcf,
        0x94, 0x70, 0x0e, 0xb8, 0x44, 0x0c, 0x07, 0x45,
        0x48, 0x89, 0x0b, 0x9c, 0x0b, 0x82, 0xce, 0x82,
        0x45, 0x1a, 0xd1, 0x8b, 0x78, 0x06, 0xc1, 0x64,
        0x1c, 0xee, 0xc9, 0x83, 0x8e, 0x45, 0x61, 0x8a,
        0x48, 0x85, 0xcb, 0xc9, 0x8e, 0x4d, 0x29, 0x78,
        0xff, 0x8e, 0x3e, 0x0f, 0xf0, 0x1a, 0x0d, 0x1a
    };

    static final int DETECT_TRAP = 10, LOCATE = 14, CONJURE = 32;
    static final int CURE = 9, MASS_CURE = 20, PROTECTION = 21, HEAL = 25, GREAT_HEAL = 44, RESTORATION = 63, RESURRECT = 68;

    static final int FIRE_BLAST = 18, PARALYZE = 28, POISON = 30, SLEEP = 31, LIGHTNING = 33, DEATH_BOLT = 57;
    static final int CURSE = 24, PROTECT_ALL = 27, MASS_CURSE = 35, REVEAL = 37, CHARM = 40,
            INVISIBILITY = 45, MASS_SLEEP = 47, CAUSE_FEAR = 48, MASS_CHARM = 61, MASS_MIGHT = 62, INVISIBILITY_ALL = 67;
    static final int COMBAT_RANGE = 9;

    static boolean offensive(int id) {
        return weaponEvent(id) || id == POISON || id == SLEEP || id == CURSE || id == CHARM;
    }

    static boolean weaponEvent(int id) {
        return id == FIRE_BLAST || id == PARALYZE || id == LIGHTNING || id == DEATH_BOLT;
    }

    static boolean targeted(int id) {
        return offensive(id) || id == INVISIBILITY || id == 0 || id == CURE || id == PROTECTION || id == HEAL || id == GREAT_HEAL || id == RESURRECT;
    }

    static final int DOUSE = 2, IGNITE = 6, DESTROY_TRAP = 16, ENCHANT = 17, TELEKINESIS = 22,
            MARK = 34, RECALL = 36, UNLOCK_MAGIC = 39, CLONE = 49, CREATE_GOLD = 56, DEATH_VORTEX = 65;

    static final int DISPEL_FIELD = 42, EXPLOSION = 43, FIRE_RING = 50, DELAYED_BLAST = 58;

    static boolean tileTarget(int id) {
        return id == DESTROY_TRAP || id == DEATH_VORTEX || id == EXPLOSION || id == 46
                || id == FIRE_RING || id == 53 || id == 54 || id == DELAYED_BLAST
                || id == 59 || id == 60 || id == 70;
    }

    static boolean worldTarget(int id) {
        return tileTarget(id) || id == DOUSE || id == IGNITE || id == DISPEL_FIELD || id == ENCHANT || id == TELEKINESIS
                || id == MARK || id == RECALL || id == UNLOCK_MAGIC || id == CLONE || id == CREATE_GOLD;
    }

    static boolean supported(int id) {
        return id >= 0 && id < NAMES.length;
    }

    static final String[] DESCRIPTIONS = {
        // Linear
        "Wake a sleeping companion. Choose the party member who should rise and rejoin the group.",
        "Call down a storm under clear skies, or calm the weather if a storm is already raging.",
        "Snuff out a single small, ordinary flame. Enchanted fires resist this spell.",
        "Send sparks of many colors dancing through the air. The display is harmless to onlookers.",
        "Cast a brief glow around the party, enough to find your bearings in the dark.",
        "Return the party to Lord British's castle for healing and revival. This plea for aid can be used only once.",
        "Send a spark to light a torch, candle or lamp from a distance. A powder keg explodes on impact.",
        "Make a sudden clap of thunder echo across the land. The sound alone brings neither rain nor lightning.",
        // Circle 8
        "Conjure a serving of food for each member of the party. The food can be eaten now or saved for later.",
        "Cleanse one companion of poison and relieve paralysis. Use Heal to mend wounds.",
        "Expose nearby traps within sight of the party. Revealing a trap leaves it armed.",
        "Extinguish ordinary flames throughout the surrounding area in a single casting.",
        "Kindle nearby lights all at once, illuminating a room without lighting each lamp by hand.",
        "Surround the party with a steady light that lasts longer than Glimmer.",
        "Read your latitude and longitude without a sextant. The spell works even beneath the ground.",
        "Rouse nearby sleepers together, sparing you the need to awaken each companion in turn.",
        // Circle 16
        "Disarm one trap you have found. Any other traps nearby remain dangerous.",
        "Imbue a stack of ordinary arrows or crossbow bolts with magic, enchanting the whole stack at once.",
        "Hurl a burst of flame at a single foe, burning the creature it strikes.",
        "Fill the area around the party with lasting light. Its glow outlasts both Light and Glimmer.",
        "Purge poison and relieve paralysis throughout the party in a single casting.",
        "Wrap one person in a temporary ward that makes enemy blows less likely to land.",
        "Use an object from afar. A distant lever or switch can be operated without walking up to it.",
        "Send your sight ahead to scout beyond walls and other obstacles while the party stays behind.",
        // Circle 24
        "Hurl a curse at one foe. A successful curse lowers strength, dexterity, intelligence and combat skill by three for a time.",
        "Restore half the health a wounded person has lost. Great Heal can mend the remaining injuries.",
        "Call a cloud of biting insects to harry nearby enemies from every direction.",
        "Extend the ward of Protection to the entire party, making each companion harder to hit.",
        "Hold a single foe motionless for a short time, giving the party a chance to escape or act.",
        "View a map of Britannia with your present position marked upon it.",
        "Afflict one enemy with poison. The victim continues to lose health until the poison wears off or is cured.",
        "Send one foe into a magical sleep, leaving the creature unable to act until it wakes.",
        // Circle 32
        "Call a wild animal to your side. The creature fights against the party's enemies.",
        "Call a bolt of lightning down upon a chosen foe, striking it with electrical force.",
        "Bind a virtue stone to your current location. Marking it again replaces its previous destination.",
        "Attempt to curse each visible creature outside the party nearby. Each curse temporarily weakens all four combat attributes.",
        "Travel with the party to the place stored in a virtue stone. First use Mark at the destination.",
        "Strip away nearby invisibility, bringing hidden creatures and objects back into view.",
        "Speak with spirits of the recently departed. The power to hear them fades at sunrise.",
        "Break the enchantment sealing a magically locked door or chest so it can be opened.",
        // Circle 40
        "Send a magical bolt at one enemy. If the target fails to resist, it fights for your side for a time.",
        "Compel nearby creatures and people to dance. The caster and companions remain free to act.",
        "Remove a magical barrier at the chosen spot, clearing a path through a field of fire, poison, sleep or energy.",
        "Launch a fiery orb that bursts at its destination. Anyone close to the impact may be caught in the blast.",
        "Mend all of one person's wounds, restoring the health that Heal would recover only in part.",
        "Hide one party member for a time. Creatures that see through invisibility can still attack.",
        "Raise a wall of flames across a passage. Anyone attempting to cross it risks being burned.",
        "Put nearby visible creatures outside the party to sleep. Bystanders can also be affected.",
        // Circle 48
        "Drive intelligent creatures outside the party to flee. Nearby bystanders can also be affected.",
        "Make a copy of a mortal creature. The copy shares the original's allegiance, so choose an ally carefully.",
        "Encircle a target with flames. Anyone entering or leaving the ring risks being burned.",
        "Set the ground ablaze beneath each enemy the caster can see, striking several foes at once.",
        "Call up a storm of magical energy that lashes out at nearby foes at random.",
        "Lay down a poisonous barrier. Creatures that touch it become poisoned even if they pass through.",
        "Place a magical barrier across a path. Creatures entering the field fall asleep.",
        "Shake the ground beneath nearby enemies, throwing them off balance and disrupting their attack.",
        // Circle 56
        "Transmute a single piece of lead into ten gold nuggets.",
        "Send a bolt of deadly magic at one creature. A susceptible victim dies when the bolt strikes.",
        "Place an explosive enchantment on a target. The delay gives you time to move the party clear of the blast.",
        "Raise a barrier of crackling energy that shocks creatures attempting to cross it.",
        "Release an electrified fog that spreads out from the caster and shocks enemies caught in its path.",
        "Attempt to charm nearby visible creatures outside the party. Those affected temporarily fight on your side.",
        "Temporarily increase each companion's strength, dexterity, intelligence and combat skill by up to 15 points each.",
        "Restore the entire party to health, healing wounds and lifting poison, paralysis and harmful enchantments.",
        // Circle 64
        "Destroy nearly all life in Britannia, including friends and companions. The devastation is permanent.",
        "Create a wandering vortex of death. Once released, it moves at random and can kill friend and foe alike.",
        "Strike down susceptible creatures in sight, sparing the caster and companions but endangering bystanders.",
        "Veil the entire party from detection for a time, allowing companions to travel unseen together.",
        "Restore life to a fallen companion by casting the spell on their body.",
        "Call a powerful creature to aid the party in battle. It fights alongside you against your enemies.",
        "Send eight spinning magical blades toward a chosen target, cutting through creatures in their path.",
        "Freeze time for the world around you. The party can move and act while everyone else stands still.",};
}
