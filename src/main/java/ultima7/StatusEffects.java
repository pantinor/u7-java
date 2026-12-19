package ultima7;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Random;
import ultima7.GameData.ObjectEntry;

final class StatusEffects {

    static final int INVISIBLE = 0, CHARM = 2, CURSE = 3, PARALYSIS = 7,
            POISON = 8, PROTECTION = 9, MIGHT = 12;
    private static final int[] FLAGS = {INVISIBLE, CHARM, CURSE, PARALYSIS, POISON, PROTECTION, MIGHT};

    static final class Timers {

        double[] remaining = new double[MIGHT + 1];
        double poisonIn;
        int allegiance = -1;

        Timers copy() {
            Timers t = new Timers();
            t.remaining = remaining.clone();
            t.poisonIn = poisonIn;
            t.allegiance = allegiance;
            return t;
        }
    }

    private final UsecodeWorld world;
    private final Random random;
    private final IdentityHashMap<ObjectEntry, Timers> active = new IdentityHashMap<>();
    private final ArrayList<ObjectEntry> actors = new ArrayList<>();

    StatusEffects(UsecodeWorld world, Random random) {
        this.world = world;
        this.random = random;
    }

    void initialize(ObjectEntry actor, long flags) {
        for (int bit : FLAGS) {
            if ((flags & (1L << bit)) != 0) {
                change(actor, bit, true, CombatAI.GOOD);
            }
        }
    }

    double remaining(ObjectEntry actor, int bit) {
        Timers timers = active.get(actor);
        return timers == null ? 0 : timers.remaining[bit];
    }

    Timers snapshot(ObjectEntry actor) {
        Timers t = active.get(actor);
        return t == null ? null : t.copy();
    }

    void restore(ObjectEntry actor, Timers t) {
        active.remove(actor);
        if (t == null) {
            return;
        }
        SaveGame.require(t.remaining != null && t.remaining.length == MIGHT + 1
                && t.allegiance >= -1 && t.allegiance <= 3
                && Double.isFinite(t.poisonIn) && t.poisonIn >= 0, "Invalid effect timers");
        for (int bit : FLAGS) {
            double time = t.remaining[bit];
            SaveGame.require(Double.isFinite(time) && time >= 0
                    && (time == 0 || (world.rawFlags(actor) & 1L << bit) != 0), "Invalid timed flag");
        }
        active.put(actor, t.copy());
    }

    void clear(ObjectEntry actor) {
        Timers t = active.remove(actor);
        if (t != null) {
            for (int bit : FLAGS) {
                if (t.remaining[bit] > 0) {
                    world.setFlag(actor, bit, false);
                }
            }
        }
    }

    int alignment(ObjectEntry actor, int base) {
        Timers t = active.get(actor);
        return t != null && t.allegiance >= 0 ? t.allegiance : base;
    }

    void change(ObjectEntry actor, int bit, boolean on, int allegiance) {
        int spread;
        switch (bit) {
            case INVISIBLE:
            case PROTECTION:
                spread = 20;
                break;
            case CHARM:
            case CURSE:
            case PARALYSIS:
            case MIGHT:
                spread = 60;
                break;
            case POISON:
                spread = 120;
                break;
            default:
                return;
        }
        Timers t = active.get(actor);
        if (on && t == null) {
            t = new Timers();
            active.put(actor, t);
        }
        if (t == null) {
            return;
        }
        if (bit == CHARM) {
            t.allegiance = on ? allegiance : -1;
        }
        if (bit == POISON) {
            // Repeated hits must not indefinitely postpone the first tick.
            if (!on) {
                t.poisonIn = 0;
            } else if (t.poisonIn == 0) {
                t.poisonIn = 5;
            }
        }
        t.remaining[bit] = on ? 60 + random.nextDouble() * spread : 0;
        for (int flag : FLAGS) {
            if (t.remaining[flag] > 0) {
                return;
            }
        }
        active.remove(actor);
    }

    void update(double elapsed) {
        if (active.isEmpty()) {
            return;
        }

        actors.addAll(active.keySet());
        
        for (ObjectEntry actor : actors) {
            Timers t = active.get(actor);
            if (t == null) {
                continue;
            }
            for (int bit : FLAGS) {
                if (t.remaining[bit] > 0 && (t.remaining[bit] -= elapsed) <= 0) {
                    world.setFlag(actor, bit, false);
                }
            }
            if (t.remaining[POISON] > 0 && (t.poisonIn -= elapsed) <= 0) {
                t.poisonIn += 10 + random.nextDouble() * 10;
                if (world.hasCombatant(actor) && world.health(actor) > 0) {
                    world.poisonPulse(actor, random.nextInt(3));
                }
            }
        }
        actors.clear();
    }
}
