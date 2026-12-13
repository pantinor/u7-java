package ultima7;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import ultima7.GameData.ShapeRecord;

final class MonsterData {

    private static final int SIZE = 25;
    static final int FLY = 1, SWIM = 2, WALK = 4, ETHEREAL = 8;
    final int strength, dexterity, intelligence, combat, alignment, movement;

    private MonsterData(int str, int dex, int intel, int combat, int alignment, int movement) {
        this.strength = str;
        this.dexterity = dex;
        this.intelligence = intel;
        this.combat = combat;
        this.alignment = alignment;
        this.movement = movement;
    }

    static void load(Path file, List<ShapeRecord> records) throws IOException {
        decode(Files.readAllBytes(file), records);
    }

    static void decode(byte[] data, List<ShapeRecord> records) throws IOException {
        if (data.length == 0 || data.length != 1 + (data[0] & 255) * SIZE) {
            throw new IOException("Invalid MONSTERS.DAT record count");
        }
        MonsterData defaults = new MonsterData(10, 10, 10, 10, 0, WALK);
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
            records.get(shape).monster = new MonsterData((data[p + 2] & 255) >> 2,
                    (data[p + 3] & 255) >> 2, (data[p + 4] & 255) >> 2,
                    (data[p + 5] & 255) >> 2, data[p + 5] & 3, data[p + 9] & 255);
        }
    }

    boolean stationary() {
        return (movement & (FLY | SWIM | WALK | ETHEREAL)) == 0;
    }

    void initialize(NpcLoader.Npc npc, Random random) {
        int[] p = npc.properties;
        p[0] = p[3] = roll(strength, random);
        p[1] = roll(dexterity, random);
        p[2] = roll(intelligence, random);
        p[4] = roll(combat, random);
        p[9] = 18;
    }

    private static int roll(int value, Random random) {
        if (value > 7) {
            return value + random.nextInt(5) + random.nextInt(5) - 4;
        }
        return value == 0 ? 1 : 1 + random.nextInt(value) + random.nextInt(value);
    }
}
