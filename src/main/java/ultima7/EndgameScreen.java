package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.viewport.FitViewport;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

final class EndgameScreen extends ScreenAdapter {
    private enum Scene {
        GATE, GUARDIAN, DESTROYED, SAVED, WARNING, RECOVERY, MURDERS, BATLIN, SERPENT, VICTORY, CREDITS
    }

    private final EndgameData data;
    private final GameMusic music;
    private final GuardianSpeech voice;
    private final Runnable done;
    private final boolean replay;
    private final FitViewport view = new FitViewport(1280, 800);
    private final SpriteBatch batch = new SpriteBatch();
    private final Pixmap pixels = new Pixmap(320, 200, Pixmap.Format.RGBA8888);
    private final IntBuffer buffer = pixels.getPixels().order(ByteOrder.BIG_ENDIAN).asIntBuffer();
    private final Texture texture = new Texture(320, 200, Pixmap.Format.RGBA8888);
    private final BitmapFont font;
    private final Color savedColor = new Color();
    private Scene scene;
    private float time, duration;
    private byte[] shown;
    private boolean subtitles = true, skip, advance, paused, spoken;
    private final InputAdapter input = new InputAdapter() {
        @Override public boolean keyDown(int key) {
            if (key == Input.Keys.ESCAPE) skip = true;
            if (key == Input.Keys.SPACE || key == Input.Keys.ENTER) advance = true;
            if (key == Input.Keys.S) subtitles = !subtitles;
            return true;
        }
    };

    EndgameScreen(EndgameData data, GameMusic music, BitmapFont font, boolean replay, Runnable done) {
        this.data = data;
        this.music = music;
        this.font = font;
        this.replay = replay;
        this.done = done;
        voice = new GuardianSpeech(data.voices, Gdx.audio);
    }

    @Override public void show() {
        Gdx.input.setInputProcessor(input);
        begin(Scene.GATE);
    }

    @Override public void resize(int width, int height) {
        view.update(width, height, true);
    }

    private void begin(Scene next) {
        scene = next;
        voice.close();
        time = 0;
        switch (scene) {
            case GATE:
                music.ending(1);
                duration = (240 + data.movies.get(0).frames.length - 1) * data.movies.get(0).seconds + 1.2f;
                break;
            case GUARDIAN:
                music.ending(2);
                voice.play(1, music.effectsVolume());
                duration = 11.5f;
                break;
            case WARNING:
                voice.play(2, music.effectsVolume());
                duration = 30;
                break;
            case RECOVERY: duration = 12; break;
            case MURDERS:
            case BATLIN: duration = 10; break;
            case SERPENT: duration = 7; break;
            case CREDITS:
                music.stop();
                music.credits();
                duration = data.credits.isEmpty() ? 0 : (850 + 31 * data.credits.size()) / 56f;
                break;
            default: duration = 5;
        }
    }

    @Override public void render(float delta) {
        if (paused) return;
        time += delta;
        if (advance || skip || time >= duration) {
            if (scene == Scene.CREDITS || (skip && replay)) {
                done.run();
                return;
            }
            Scene next = skip ? Scene.CREDITS : Scene.values()[scene.ordinal() + 1];
            if (replay && next == Scene.VICTORY) next = Scene.CREDITS;
            begin(next);
            advance = skip = false;
        }
        Gdx.gl.glClearColor(0, 0, 0, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        view.apply();
        batch.setProjectionMatrix(view.getCamera().combined);
        batch.begin();
        savedColor.set(font.getColor());
        float scaleX = font.getData().scaleX, scaleY = font.getData().scaleY;
        float fade = Math.min(1, Math.min(time, duration - time));
        switch (scene) {
            case GATE:
                int frame = Math.max(0, (int)(time / data.movies.get(0).seconds) - 239);
                movie(0, frame, Math.min(1, time));
                if (frame >= 150) {
                    if (!spoken) {
                        spoken = true;
                        voice.play(0, music.effectsVolume());
                    }
                    if (subtitles) caption(data.cards[0], 84, 1);
                }
                break;
            case GUARDIAN:
                float brightness = Math.min(1, duration - time);
                movie(1, (int)(time / data.movies.get(1).seconds), brightness);
                if (subtitles) caption(data.cards[1], 84, brightness);
                break;
            case WARNING:
                var warning = data.movies.get(2);
                movie(2, (int)(time / warning.seconds) % warning.frames.length, fade);
                if (subtitles) caption(data.cards[4], 220, fade);
                break;
            case CREDITS:
                credits();
                break;
            default:
                String text = scene == Scene.VICTORY ? "Congratulations!\nYou have completed Ultima VII."
                        : data.cards[scene.ordinal()];
                font.getData().setScale(1.45f);
                font.setColor(1, .87f, .61f, fade);
                font.draw(batch, text, 80, 400 + text.lines().count() * font.getLineHeight() / 2, 1120, Align.center, true);
        }
        font.getData().setScale(scaleX, scaleY);
        font.setColor(savedColor);
        batch.end();
    }

    private void movie(int index, int frame, float brightness) {
        var movie = data.movies.get(index);
        byte[] indices = movie.frames[Math.min(frame, movie.frames.length - 1)];
        if (indices != shown) {
            buffer.clear();
            for (byte pixel : indices) buffer.put(movie.palette[pixel & 255]);
            texture.draw(pixels, 0, 0);
            shown = indices;
        }
        batch.setColor(brightness, brightness, brightness, 1);
        batch.draw(texture, 0, 0, 1280, 800);
        batch.setColor(Color.WHITE);
    }

    private void caption(String text, int top, float alpha) {
        font.getData().setScale(1.2f);
        font.setColor(0, 0, 0, alpha);
        font.draw(batch, text, 42, top - 2, 1200, Align.center, true);
        font.setColor(1, 1, 1, alpha);
        font.draw(batch, text, 40, top, 1200, Align.center, true);
    }

    private void credits() {
        for (int i = 0; i < data.credits.size(); i++) {
            float y = time * 56 - i * 31;
            if (y < 0 || y > 840) continue;
            String line = data.credits.get(i);
            int split = line.indexOf('\t');
            if (split < 0) {
                font.setColor(1, .87f, .61f, 1);
                font.draw(batch, line, 20, y, 1240, Align.center, false);
            } else {
                font.setColor(.86f, .85f, .79f, 1);
                font.draw(batch, line.substring(0, split), 10, y, 618, Align.right, false);
                font.setColor(1, .87f, .61f, 1);
                font.draw(batch, line.substring(split + 1), 652, y, 618, Align.left, false);
            }
        }
    }

    @Override public void pause() { paused = true; voice.pause(); }
    @Override public void resume() { paused = false; voice.resume(); }

    @Override public void hide() {
        if (Gdx.input.getInputProcessor() == input) Gdx.input.setInputProcessor(null);
    }

    @Override public void dispose() {
        voice.close();
        music.stop();
        texture.dispose();
        pixels.dispose();
        batch.dispose();
    }
}
