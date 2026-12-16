package ultima7;

import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class Progression {

    static final int TRAINING = 7, EXPERIENCE = 8;
    static final int MAX_XP = 999999, MAX_TRAINING = 255;

    private Progression() {
    }

    static int level(int experience) {
        return 32 - Integer.numberOfLeadingZeros(Math.max(1, experience / 50));
    }

    static int nextLevelXp(int level) {
        return 100 << (level - 1);
    }

    static int award(int[] stats, int amount) {
        if (amount <= 0 || stats[EXPERIENCE] >= MAX_XP) {
            return 0;
        }
        int before = stats[EXPERIENCE];
        stats[EXPERIENCE] = Math.min(MAX_XP, before + amount / 2);
        int gained = level(stats[EXPERIENCE]) - level(before);
        stats[TRAINING] = Math.min(MAX_TRAINING, stats[TRAINING] + 3 * gained);
        return stats[EXPERIENCE] - before;
    }

    static int reachBonus(int reach) {
        return reach > 5 ? 2 : reach > 3 ? 1 : 0;
    }

    static int combatScore(ObjectEntry defeated, int[] stats, Inventory inventory) {
        int combat = stats[4];
        int score = stats[0] + combat + (stats[1] + 1) / 3 + stats[2] / 5;
        int immune = 0, vulnerable = 0;
        ShapeRecord body = inventory.record(defeated);
        if (body != null && body.monster != null) {
            MonsterData m = body.monster;
            score += m.armor + m.damage + m.traitScore;
            immune = m.immune;
            vulnerable = m.vulnerable;
        }

        for (ObjectEntry item : defeated.contents) {
            if (item.owner != defeated) {
                continue;
            }
            ShapeRecord info = inventory.record(item);
            if (info == null) {
                continue;
            }
            score += Math.max(0, info.armor);
            immune |= info.armorImmunity;
            if (info.damage < 0) {
                continue;
            }
            score += info.damage + info.weaponBonus + (info.autoHit ? 10 : 0);
            switch (info.weaponUse) {
                case 1:
                    score += combat / 5;
                    break;
                case 2:
                    score += combat / 3;
                    break;
                case 3:
                    score += info.weaponRange / 2;
                    break;
                default:
                    score += reachBonus(info.weaponRange);
            }
        }
        return Math.max(1, score + Integer.bitCount(immune) - Integer.bitCount(vulnerable & ~immune));
    }
}
