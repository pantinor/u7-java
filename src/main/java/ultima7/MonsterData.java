package ultima7;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;

final class MonsterData {

    private static final int SIZE = 25;
    static final int FLY = 1, SWIM = 2, WALK = 4, ETHEREAL = 8,
            NO_BODY = 16, GAZER = 32, START_INVISIBLE = 64, SEE_INVISIBLE = 128;
    final int strength, dexterity, intelligence, combat, alignment, movement;
    final int armor, damage, reach, vulnerable, immune, attackSound;
    final boolean splits, cannotDie, powerSafe, deathSafe, noBody, startsInvisible, silent, bloodless;
    final int category;
    final int traitScore, powerImmunity;
    private int equipment;
    private byte[] loot;

    private MonsterData(byte[] data, int p) {
        strength = (data[p + 2] & 255) >> 2;
        dexterity = (data[p + 3] & 255) >> 2;
        intelligence = (data[p + 4] & 255) >> 2;
        combat = (data[p + 5] & 255) >> 2;
        alignment = data[p + 5] & 3;
        armor = (data[p + 6] & 255) >> 4;
        splits = (data[p + 6] & 1) != 0;
        cannotDie = (data[p + 6] & 2) != 0;
        powerSafe = (data[p + 6] & 4) != 0;
        deathSafe = (data[p + 6] & 8) != 0;
        reach = data[p + 8] & 15;
        damage = (data[p + 8] & 255) >> 4;
        movement = data[p + 9] & 255;

        noBody = (movement & NO_BODY) != 0;
        startsInvisible = (movement & START_INVISIBLE) != 0;
        silent = (data[p + 12] & 32) != 0;
        bloodless = (data[p + 12] & 64) != 0;
        category = data[p + 13] & 7;
        // Map the low stat bits to WEAPONS.DAT powers. Power-safe excludes poison.
        powerImmunity = (data[p + 2] & 3) | ((data[p + 3] & 1) << 2)
                | ((data[p + 3] & 2) << 3) | ((data[p + 4] & 1) << 3)
                | (powerSafe ? 0x17 : 0);
        traitScore = Integer.bitCount(data[p + 2] & 3) + Integer.bitCount(data[p + 3] & 3)
                + Integer.bitCount(data[p + 4] & 3) + (deathSafe ? 1 : 0)
                + (powerSafe ? 8 : 0) + (splits ? 2 : 0)
                + Integer.bitCount(movement & (FLY | SWIM))
                + 2 * Integer.bitCount(movement & (ETHEREAL | GAZER | SEE_INVISIBLE))
                + (startsInvisible ? 8 : 0) + Progression.reachBonus(reach);

        vulnerable = data[p + 10] & 255;
        immune = data[p + 11] & 255;
        attackSound = data[p + 17] - 1;
        equipment = data[p + 14] & 255;
    }

    private MonsterData() {
        strength = dexterity = intelligence = combat = 10;
        alignment = armor = damage = vulnerable = immune = 0;
        splits = cannotDie = powerSafe = deathSafe = noBody = startsInvisible = silent = bloodless = false;
        category = 0;
        reach = 1;
        movement = WALK;
        traitScore = powerImmunity = 0;
        attackSound = -1;
    }

    static void load(Path file, List<ShapeRecord> records) throws IOException {
        decode(Files.readAllBytes(file), records);
        byte[] table = Files.readAllBytes(file.resolveSibling("EQUIP.DAT"));
        if (table.length == 0 || table.length != 1 + (table[0] & 255) * 60) {
            throw new IOException("Invalid EQUIP.DAT record count");
        }
        for (ShapeRecord shape : records) {
            if (shape == null || shape.monster == null) {
                continue;
            }
            int id = shape.monster.equipment;
            if (id > 0 && id <= (table[0] & 255)) {
                int offset = 1 + (id - 1) * 60;
                shape.monster.loot = java.util.Arrays.copyOfRange(table, offset, offset + 60);
            }
        }
    }

    void equip(GameData.ObjectEntry actor, Inventory inventory, Random random) {
        if (loot == null) {
            return;
        }

        for (int p = 0; p < loot.length; p += 6) {
            int id = (loot[p] & 255) | (loot[p + 1] & 255) << 8;
            int count = loot[p + 3] & 255;
            if (id == 0 || count == 0 || random.nextInt(100) >= (loot[p + 2] & 255)
                    || id >= inventory.records.size()) {
                continue;
            }
            ShapeRecord item = inventory.records.get(id);
            if (item == null) {
                continue;
            }
            if (id == 377) {
                for (int i = 0; i < count; i++) {
                    inventory.addLoot(actor, 1, id, 0, foodFrame(actor.shapeIndex, item, random));
                }
            } else if (item.ammo == -2) {
                inventory.addLoot(actor, 1, id, count, 0);
            } else {
                if (item.getShapeClass() == ShapeClass.QUANTITY) {
                    count = 1 + random.nextInt(count);
                }
                inventory.addLoot(actor, count, id, 0, 0);
            }
            if (item.ammo > 0) {
                inventory.addLoot(actor, 2 + random.nextInt(10) + random.nextInt(10), item.ammo, 0, 0);
            }
        }
        Equipment.initialize(actor, inventory.records);
        MonsterAbilities.readySpell(actor, inventory, null);
    }

    private static int foodFrame(int shape, ShapeRecord food, Random random) {
        switch (shape) {
            case 498:
                return 10;
            case 500:
            case 811:
                return 9;
            case 502:
                return 14;
            case 509:
                return 12;
            case 970:
                return 8;
            case 727:
                return 23;
            case 329:
                return 11;
            default:
                return random.nextInt(food.frames.length);
        }
    }

    static void decode(byte[] data, List<ShapeRecord> records) throws IOException {
        if (data.length == 0 || data.length != 1 + (data[0] & 255) * SIZE) {
            throw new IOException("Invalid MONSTERS.DAT record count");
        }
        MonsterData defaults = new MonsterData();
        for (ShapeRecord record : records) {
            if (record != null && record.isNpc()) {
                record.monster = defaults;
            }
        }
        for (int p = 1; p < data.length; p += SIZE) {
            int shape = (data[p] & 255) | (data[p + 1] & 255) << 8;
            if (shape >= records.size() || records.get(shape) == null) {
                throw new IOException("Invalid monster shape " + shape);
            }
            records.get(shape).monster = new MonsterData(data, p);
        }
    }

    boolean swimOnly() {
        return (movement & (SWIM | FLY | WALK | ETHEREAL)) == SWIM;
    }

    boolean stationary() {
        return (movement & (FLY | SWIM | WALK | ETHEREAL)) == 0;
    }

    // BG eggspawn.c selects a category column with successive one-in-N rolls.
    private static final int[][] MODES = {{0, 8, 7}, {1}, {0, 8}, {6, 5, 1, 2}, {3}};
    private static final int[][] ODDS = {{5, 2}, {}, {2}, {2, 2, 2}, {}};

    private int attackMode(Random random) {
        if (category < 1 || category > MODES.length) return 0;
        int row = category - 1, column = 0;
        while (column < ODDS[row].length && random.nextInt(ODDS[row][column]) != 0) column++;
        return MODES[row][column];
    }

    void initialize(NpcLoader.Npc npc, Random random) {
        int[] p = npc.properties;
        p[0] = p[3] = roll(strength, random);
        p[1] = roll(dexterity, random);
        p[2] = roll(intelligence, random);
        p[4] = roll(combat, random);
        p[5] = p[6] = p[2];
        p[9] = 18;
        if (npc.schedule == NpcSimulation.COMBAT) npc.attackMode = attackMode(random);
    }

    private static int roll(int value, Random random) {
        if (value > 7) {
            return value + random.nextInt(5) + random.nextInt(5) - 4;
        }
        return value == 0 ? 1 : 1 + random.nextInt(value) + random.nextInt(value);
    }
}
