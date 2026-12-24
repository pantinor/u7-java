package ultima7;

import com.badlogic.gdx.graphics.Pixmap;
import java.util.List;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.Palette;

final class WorldWeather {

    static final int CLEAR = 0, SNOW = 1, STORM = 2, SPARKLE = 3, FOG = 4, OVERCAST = 5, CLOUDS = 6;
    private int lightUntil;
    private int type, until, x = -1, y = -1;

    void addLight(int units, int minute) {
        lightUntil = Math.max(lightUntil, minute) + units / 20;
    }

    int type() {
        return type;
    }

    void set(int value, int duration, int minute, ObjectEntry source) {
        if (value < CLEAR || value > CLOUDS) {
            return;
        }
        type = value;
        until = minute + (duration == 0 ? 6000 : duration);
        x = source == null ? -1 : ActorMotion.x(source);
        y = source == null ? -1 : ActorMotion.y(source);
    }

    void update(int minute, ObjectEntry avatar) {
        if (type == CLEAR) {
            return;
        }
        if (minute >= until || (x >= 0 && avatar != null && avatar.currentChunk != null
                && Math.max(Math.abs(ActorMotion.x(avatar) - x), Math.abs(ActorMotion.y(avatar) - y)) >= 120)) {
            set(CLEAR, 0, minute, null);
        }
    }

    void capture(SaveGame.World saved) {
        saved.lightUntil = lightUntil;
        saved.weather = type;
        saved.weatherUntil = until;
        saved.weatherX = x;
        saved.weatherY = y;
    }

    void restore(SaveGame.World saved) {
        SaveGame.require(saved.weather >= CLEAR && saved.weather <= CLOUDS && saved.weatherUntil >= 0,
                "Invalid weather");
        lightUntil = saved.lightUntil;
        type = saved.weather;
        until = saved.weatherUntil;
        x = saved.weatherX;
        y = saved.weatherY;
    }

    void discardDistantSparkles(ObjectEntry egg) {
        if (type == SPARKLE && egg.egg.data1 == SPARKLE && egg.currentChunk != null && x == ActorMotion.x(egg) && y == ActorMotion.y(egg)) {
            set(CLEAR, 0, 0, null);
        }
    }

    private int palette(int hour, boolean dungeon, int lights, boolean magic) {
        if (dungeon || hour < 5 || hour >= 20) {
            if (magic) {
                return Palette.SPELL;
            }
            if (lights > 0) {
                return lights == 1 ? Palette.SINGLE_LIGHT : Palette.MANY_LIGHTS;
            }
            return !dungeon && hour == 20 ? Palette.DAWN : Palette.NIGHT;
        }
        if (type == FOG) {
            return Palette.FOG;
        }
        if (type == STORM || type == SNOW || type == OVERCAST) {
            return Palette.OVERCAST;
        }
        return hour == 5 ? Palette.DAWN : Palette.DAY;
    }

    void colors(List<Palette> palettes, int[] colors, int minute, double seconds,
            boolean dungeon, boolean inside, int lights) {
        int hour = minute / 60 % 24;
        Palette from = palettes.get(palette(hour, dungeon, lights, minute < lightUntil));
        Palette to = palettes.get(palette((hour + 1) % 24, dungeon, lights, minute < lightUntil));
        float blend = (float) ((minute % 60 + seconds % NpcSimulation.GAME_MINUTE_SECONDS
                / NpcSimulation.GAME_MINUTE_SECONDS) / 60);
        if (!inside && !dungeon && type == STORM) {
            double flash = Math.abs(seconds % 13 - 8);
            if (flash < .18) {
                to = palettes.get(Palette.LIGHTNING);
                blend = (float) ((1 - flash / .18) * .55);
            }
        }
        for (int i = 0; i < colors.length; i++) {
            int rgb = 0;
            for (int c = i * 3; c < i * 3 + 3; c++) {
                int a = from.palette[c];
                rgb = rgb << 8 | Math.round(a + (to.palette[c] - a) * blend);
            }
            colors[i] = rgb << 8 | 255;
        }
    }

    void draw(Pixmap image, double seconds, boolean inside) {
        if (type == CLEAR || (inside && type != SPARKLE)) {
            return;
        }
        int w = image.getWidth(), h = image.getHeight();
        image.setBlending(Pixmap.Blending.SourceOver);
        if (type == CLOUDS || type == OVERCAST || type == STORM) {
            for (int i = 0; i < 5; i++) {
                int cx = (int) ((i * 223 + seconds * 9) % (w + 160)) - 80;
                int cy = (i * 137 + 53) % h;
                image.setColor(0x1825410b);
                for (int r = 18; r <= 58; r += 8) {
                    image.fillCircle(cx, cy, r);
                    image.fillCircle(cx + 34, cy + 8, r * 2 / 3);
                }
            }
        }
        if (type != STORM && type != SNOW && type != SPARKLE) {
            return;
        }
        int count = type == STORM ? 210 : type == SNOW ? 125 : 55;
        for (int i = 0; i < count; i++) {
            int seed = i * 0x9e3779b9;
            seed ^= seed >>> 16;
            seed *= 0x85ebca6b;
            double phase = seconds + i * 13.71;
            int px = (int) (((seed & 65535) + (type == STORM ? seconds * (65 + i % 9) : 10 * Math.sin(phase)) + w) % w);
            int py = (int) (((seed >>> 16) + seconds * (type == STORM ? 290 + i % 41 : 13 + i % 17)) % h);
            if (type == STORM) {
                image.setColor(0xbad9ef90);
                image.drawLine(px, py, px + 1, py + 5);
            } else if (type == SNOW) {
                image.setColor(0xf5faffce);
                image.fillRectangle(px, py, 1 + i % 2, 1 + i % 2);
            } else if (Math.sin(phase * 4) > .35) {
                image.setColor(0xffef9bdd);
                image.drawLine(px - 1, py, px + 1, py);
                image.drawLine(px, py - 1, px, py + 1);
            }
        }
    }
}
