package ultima7;

import com.badlogic.gdx.audio.Sound;
import java.util.Random;
import java.util.function.IntFunction;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.Shape;

final class AmbientSounds implements AutoCloseable {

    private static final int RANGE = 24;
    private static final int CHUNK = GameData.TILES_PER_CHUNK;
    private final WorldCollision world;
    private final Random random;
    private final Source[] loops = new Source[115];
    private final Source clock = new Source(), bubbles = new Source(), cave = new Source(),
            energy = new Source(), poison = new Source();
    private final Sound[] effects = new Sound[104];
    private final long[] voices = new long[effects.length];
    private float scanDelay, wildlifeDelay = 5, tickDelay, bubbleDelay, caveDelay, chimeDelay, fieldDelay;
    private int lastHour = -1, chimes, repeats, wildlife, outdoorWeather;
    private boolean tock, wasNight;

    AmbientSounds(WorldCollision world, CombatSounds bank) {
        this(world, bank::newLoop, bank::newAmbientEffect, new Random());
    }

    AmbientSounds(WorldCollision world, IntFunction<Sound> loop, IntFunction<Sound> effect, Random random) {
        this.world = world;
        this.random = random;
        java.util.Arrays.fill(voices, -1);
        for (int id : new int[]{11, 26, 48, 49, 50, 52, 53, 59, 77, 78, 79, 80, 81, 82, 104, 113, 114}) {
            loops[id] = new Source();
            loops[id].sound = loop.apply(id);
        }
        for (int id : new int[]{11, 17, 18, 19, 52, 54, 55, 56, 57, 58, 61, 82, 85, 103}) {
            effects[id] = effect.apply(id);
        }
    }

    // Keep one voice per effect, even where dozens of shoreline tiles meet.
    private static final class Source {

        Sound sound;
        long voice = -1;
        float level, pan, target, direction;

        void consider(float amount, float balance) {
            if (amount > target) {
                target = amount;
                direction = balance;
            }
        }

        void mix(float delta, float volume) {
            if (sound == null) {
                return;
            }
            float blend = Math.min(1, delta * 6);
            level += (target - level) * blend;
            if (level < .001f && target == 0) {
                if (voice >= 0) {
                    stop();
                }
                return;
            }
            pan = voice < 0 ? direction : pan + (direction - pan) * blend;
            if (voice < 0) {
                voice = sound.loop(level * volume, 1, pan);
            } else {
                sound.setPan(voice, pan, level * volume);
            }
        }

        void stop() {
            if (voice >= 0) {
                sound.stop(voice);
            }
            voice = -1;
            level = target = 0;
        }
    }

    private void locate(int shape, int frame, int dx, int dy, int lift, int listenerLift) {
        // Black Gate shape_info SFX assignments. Share a voice across
        // shapes using the same loop, retaining the strongest source.
        Source source;
        float gain;
        switch (shape) {
            case 612:
            case 613:
            case 632:
            case 699:
            case 736:
            case 737:
            case 751:
            case 808:
            case 834:
            case 875:
            case 907:
            case 911:
            case 918:
            case 1012:
            case 1020:
            case 1022:
                source = loops[49];
                gain = .20f;
                break;
            case 794:
                source = loops[50];
                gain = .30f;
                break;
            case 893:
                source = loops[48];
                gain = .40f;
                break;
            case 942:
            case 951:
                source = loops[59];
                gain = .80f;
                break;
            case 711:
                source = loops[26];
                gain = .50f;
                break;
            case 252:
            case 695:
                source = clock;
                gain = .35f;
                break;
            case 334:
            case 335:
            case 529:
                source = bubbles;
                gain = shape == 529 ? 1 : .50f;
                break;
            case 389:
            case 391:
                source = cave;
                gain = .80f;
                break;
            case 157:
            case 776:
            case 777:
            case 779:
                source = loops[77];
                gain = .80f;
                break;
            case 305:
                source = loops[78];
                gain = .80f;
                break;
            case 230:
            case 786:
                source = loops[79];
                gain = shape == 230 ? 1 : .70f;
                break;
            case 234:
            case 235:
            case 236:
                source = loops[80];
                gain = .80f;
                break;
            case 242:
            case 243:
            case 244:
            case 968:
            case 981:
                source = loops[81];
                gain = .60f;
                break;
            case 238:
            case 239:
            case 240:
                source = loops[82];
                gain = .80f;
                break;
            case 494:
                source = loops[113];
                gain = .70f;
                break;
            case 547:
            case 548:
            case 559:
            case 562:
                source = loops[104];
                gain = .50f;
                break;
            case 685:
            case 767:
                source = loops[114];
                gain = shape == 767 ? 1 : .60f;
                break;
            case 748:
                if (frame != 1) {
                    return;
                }
                source = loops[52];
                gain = .60f;
                break;
            case 769:
                source = loops[52];
                gain = 1;
                break;
            case 768:
                source = energy;
                gain = .20f;
                break;
            case 900:
            case 902:
                source = poison;
                gain = .40f;
                break;
            case 1010:
                source = loops[11];
                gain = .60f;
                break;
            default:
                return;
        }
        GameData.ShapeRecord info = world.record(shape);
        if (info != null) {
            dx -= (info.get3dXtiles(frame) - 1) / 2;
            dy -= (info.get3dYtiles(frame) - 1) / 2;
            lift += info.get3dHeight() * 3 / 4;
        }
        // Exult measures squared distance in screen tiles, then attenuates
        // another 8/256 per lift of the listener.
        int dz = lift - listenerLift;
        int sx = 2 * Math.abs(dx) - dz, sy = 2 * Math.abs(dy) - dz;
        int distance = (sx * sx + sy * sy) / 4;
        int falloff = distance * 256 / (RANGE * RANGE) + listenerLift * 8;
        float pan = (dx - dz * .5f) / RANGE;
        source.consider(gain * (1 - falloff / 256f), Math.max(-1, Math.min(1, pan)));
    }

    private void scan(int x, int y, int z) {
        for (Source source : loops) {
            if (source != null) {
                source.target = 0;
            }
        }
        clock.target = bubbles.target = cave.target = energy.target = poison.target = 0;
        // Allow for the offset from an object's anchor to its projected center.
        int radius = RANGE + CHUNK;
        for (int cy = Math.max(0, y - radius) / CHUNK; cy <= (y + radius) / CHUNK; cy++) {
            for (int cx = Math.max(0, x - radius) / CHUNK; cx <= (x + radius) / CHUNK; cx++) {
                Chunk chunk = world.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                int dx = cx * CHUNK - x, dy = cy * CHUNK - y;
                for (ObjectEntry obj : chunk.objects) {
                    if (!obj.hidden) {
                        locate(obj.shapeIndex, obj.frameIndex, dx + obj.tx, dy + obj.ty, obj.tz, z);
                    }
                }
                for (int row = Math.max(0, -RANGE - dy); row < CHUNK && dy + row <= RANGE; row++) {
                    for (int col = Math.max(0, -RANGE - dx); col < CHUNK && dx + col <= RANGE; col++) {
                        Shape tile = chunk.shapes[row][col];
                        if (tile != null && tile.shapeIndex != 0) {
                            // Non-flat terrain is already represented by live objects.
                            GameData.ShapeRecord info = world.record(tile.shapeIndex);
                            if (info == null || info.isRawChunkBits()) {
                                locate(tile.shapeIndex, tile.frameIndex, dx + col, dy + row, 0, z);
                            }
                        }
                    }
                }
            }
        }
    }

    void update(float delta, int x, int y, int z, int hour, int weather, boolean inside,
            boolean dungeon, boolean musicPlaying, float volume) {
        if (volume <= 0) {
            stop();
            return;
        }
        boolean outdoors = !inside && !dungeon;
        int currentWeather = outdoors ? weather : WorldWeather.CLEAR;
        if ((scanDelay -= delta) <= 0 || currentWeather != outdoorWeather) {
            scan(x, y, z);
            outdoorWeather = currentWeather;
            if (currentWeather == WorldWeather.STORM) {
                loops[53].consider(.25f, 0);
            }
            if (currentWeather == WorldWeather.SNOW) {
                loops[52].consider(.20f, 0);
            }
            scanDelay = .15f;
        }
        for (Source source : loops) {
            if (source != null) {
                source.mix(delta, volume);
            }
        }

        boolean night = hour < 6 || hour >= 21;
        if (!outdoors || (!night && musicPlaying)) {
            wildlifeDelay = 2;
            repeats = 0;
        } else if ((wildlifeDelay -= delta) <= 0) {
            if (night != wasNight) {
                repeats = 0;
            }
            wasNight = night;
            if (repeats == 0) {
                int pick = random.nextInt(3);
                wildlife = night ? (pick == 2 ? -1 : 61) : (pick == 0 ? 82 : 85);
                if (!night && effects[wildlife] == null) {
                    wildlife = 85;
                }
            }
            if (wildlife < 0) {
                wildlifeDelay = 1;
            } else {
                play(wildlife, volume * .75f, random.nextFloat() - .5f);
                if (random.nextInt(++repeats + 1) == 0) {
                    wildlifeDelay = .5f + random.nextFloat();
                } else {
                    repeats = 0;
                    wildlifeDelay = 4 + random.nextFloat() * 3;
                }
            }
        }
        if (bubbles.target > 0 && (bubbleDelay -= delta) <= 0) {
            play(54 + random.nextInt(5), bubbles.target * volume, bubbles.direction);
            bubbleDelay = .6f + random.nextFloat() * 2;
        }
        if (cave.target > 0 && (caveDelay -= delta) <= 0) {
            play(103, cave.target * volume, cave.direction);
            caveDelay = 5 + random.nextFloat() * 10;
        }
        if ((energy.target > 0 || poison.target > 0) && (fieldDelay -= delta) <= 0) {
            if (energy.target > 0 && random.nextInt(100) < 20) {
                play(11, energy.target * volume, energy.direction);
            }
            if (poison.target > 0 && random.nextInt(100) < 11) {
                play(52, poison.target * volume, poison.direction);
            }
            fieldDelay = 1;
        }
        if (clock.target == 0) {
            chimes = 0;
        } else {
            if (lastHour >= 0 && hour == (lastHour + 1) % 24) {
                chimes = hour % 12 == 0 ? 12 : hour % 12;
                chimeDelay = 0;
            }
            if (chimes > 0 && (chimeDelay -= delta) <= 0) {
                play(19, clock.target * volume, clock.direction);
                chimes--;
                chimeDelay = 1.25f;
            }
            if ((tickDelay -= delta) <= 0) {
                play(tock ? 18 : 17, clock.target * volume, clock.direction);
                tock = !tock;
                tickDelay = 1;
            }
        }
        lastHour = hour;
    }

    private void play(int id, float volume, float pan) {
        if (effects[id] != null) {
            voices[id] = effects[id].play(volume, 1, pan);
        }
    }

    void stop() {
        for (Source source : loops) {
            if (source != null) {
                source.stop();
            }
        }
        for (int id = 0; id < voices.length; id++) {
            if (voices[id] >= 0) {
                effects[id].stop(voices[id]);
            }
            voices[id] = -1;
        }
        scanDelay = 0;
        repeats = chimes = 0;
        lastHour = -1;
        wildlifeDelay = 2;
    }

    @Override
    public void close() {
        stop();
        for (Source source : loops) {
            if (source != null && source.sound != null) {
                source.sound.dispose();
            }
        }
        for (Sound effect : effects) {
            if (effect != null) {
                effect.dispose();
            }
        }
    }
}
