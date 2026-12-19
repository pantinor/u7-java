package ultima7;

import java.util.function.Consumer;
import ultima7.GameData.ObjectEntry;

final class AvatarStatus {

    private enum Condition {
        UNCONSCIOUS(-1, "Unconscious", "The Avatar regained consciousness."),
        PARALYZED(StatusEffects.PARALYSIS, "Paralyzed", "The Avatar is no longer paralyzed."),
        ASLEEP(1, "Asleep", "The Avatar woke up."),
        POISONED(StatusEffects.POISON, "Poisoned", "The Avatar is no longer poisoned."),
        CURSED(StatusEffects.CURSE, "Cursed", "The Avatar's curse has lifted."),
        CHARMED(StatusEffects.CHARM, "Charmed", "The Avatar is no longer charmed.");

        final int bit;
        final String label, recovery;

        Condition(int bit, String label, String recovery) {
            this.bit = bit;
            this.label = label;
            this.recovery = recovery;
        }
    }

    private static final Condition[] CONDITIONS = Condition.values();
    private final int[] seconds = new int[CONDITIONS.length];
    private final ObjectEntry avatar;
    private final UsecodeWorld world;
    private final NpcSimulation simulation;
    private final Consumer<String> notify;
    private String text = "";

    AvatarStatus(ObjectEntry avatar, UsecodeWorld world, NpcSimulation simulation, Consumer<String> notify) {
        this.avatar = avatar;
        this.world = world;
        this.simulation = simulation;
        this.notify = notify;
        java.util.Arrays.fill(seconds, -1);
    }

    String update() {
        boolean dead = world.isDead(avatar);
        boolean down = world.health(avatar) <= 0;
        long flags = world.rawFlags(avatar);
        boolean changed = false;
        for (Condition condition : CONDITIONS) {
            // -1 means inactive. Zero means active without a predictable recovery time.
            int next = -1;
            if (!dead) {
                if (condition == Condition.UNCONSCIOUS) {
                    if (down) {
                        next = 0;
                    }
                } else if ((flags & 1L << condition.bit) != 0) {
                    if (condition == Condition.ASLEEP) {
                        if (!down && !simulation.resting()) {
                            next = (int) Math.ceil(Math.max(0, simulation.wakeAt(avatar) - simulation.elapsedSeconds()));
                        }
                    } else {
                        next = (int) Math.ceil(world.effects.remaining(avatar, condition.bit));
                    }
                }
            }
            int i = condition.ordinal();
            if (seconds[i] == next) {
                continue;
            }
            if (next == -1 && !dead && !(condition == Condition.ASLEEP && (down || simulation.resting()))) {
                notify.accept(condition.recovery);
            }
            seconds[i] = next;
            changed = true;
        }
        if (changed) {
            StringBuilder label = new StringBuilder();
            int shown = 0;
            for (Condition condition : CONDITIONS) {
                int left = seconds[condition.ordinal()];
                if (left < 0) {
                    continue;
                }
                if (shown > 0) {
                    label.append(shown % 2 == 0 ? "\n" : "   ·   ");
                }
                label.append(condition.label);
                if (left > 0) {
                    label.append("  ").append(left).append('s');
                }
                shown++;
            }
            text = label.toString();
        }
        return text;
    }
}
