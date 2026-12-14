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

    static boolean targeted(int id) {
        return id == 0 || id == 9;
    }

    static String description(int id) {
        switch (id) {
            case 0:
                return "Wake a sleeping party member.";
            case 4:
                return "Briefly illuminate your surroundings.";
            case 8:
                return "Create a meal for each party member.";
            case 9:
                return "Cure a party member of poison.";
            case 13:
                return "Illuminate dark places.";
            case 14:
                return "Learn your coordinates in Britannia.";
            case 15:
                return "Wake nearby sleepers.";
            case 19:
                return "Sustain magical light for longer.";
            default:
                return null;
        }
    }
}
