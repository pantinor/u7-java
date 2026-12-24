package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.backends.headless.HeadlessFiles;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import utils.FreeTypeSkin;
import com.badlogic.gdx.graphics.GL20;
import java.nio.file.Path;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import ultima7.GameData.Chunk;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.Palette;
import ultima7.GameData.ShapeRecord;
import ultima7.GameData.Region;
import ultima7.GameData.Shape;
import ultima7.Shapes.ShapeClass;
import static org.mockito.Mockito.*;
import static org.testng.Assert.*;

public class GameDataTest {

    @BeforeClass
    public void loadNatives() {
        GdxNativesLoader.load();
    }

    @Test
    public void shapeClassPreservesEveryLowNibbleAndIgnoresFlags() {
        ShapeRecord record = new ShapeRecord(0, 0, 0, new byte[0]);
        for (int value = 0; value < 256; value++) {
            record.tfa[1] = value;
            int id = value & 15;
            assertEquals(record.getShapeClass().id, id);
            assertEquals(record.isNpc(), id == 12 || id == 13);
            assertEquals(record.isBuilding(), id == 14);
        }
        assertSame(ShapeClass.fromId(4), ShapeClass.HAS_HP);
        assertSame(ShapeClass.fromId(-1), ShapeClass.UNKNOWN);
        assertSame(ShapeClass.fromId(16), ShapeClass.UNKNOWN);
    }

    @Test
    public void loadsAndDisposesOriginalWorld() throws Exception {
        String directory = TestGameData.directory();
        Path root = Path.of(directory);
        Graphics graphics = Gdx.graphics;
        GL20 gl = Gdx.gl;
        GL20 gl20 = Gdx.gl20;
        try {
            Gdx.graphics = new MockGraphics();
            Gdx.gl = Gdx.gl20 = mock(GL20.class, withSettings().stubOnly());
            GameData game = GameDataLoader.newGame(root);
            Frame original;
            Frame reflected;
            try {
                assertSame(game.whitePixel(), game.whitePixel());
                assertFalse(game.npcs.isEmpty());
                assertEquals(game.flags[0x3b], 0, "Opening scene starts incomplete");
                assertEquals(game.flags[0x4c], 0, "Finnigan has not been introduced");
                assertTrue(GameData.chunkAt(game.regions, 1076 / 16, 2214 / 16).objects.stream()
                        .anyMatch(item -> item.egg != null && item.egg.data2 == 0x401),
                        "New games include the Trinsic opening trigger");
                assertNotNull(game.dayPalette());
                ObjectEntry originalBook = GameData.chunkAt(game.regions, 885 / 16, 1127 / 16).objects.stream()
                        .filter(o -> o.shapeIndex == Spellbook.SHAPE).findFirst().orElseThrow();
                assertTrue(originalBook.spellbook.knows(13));
                assertFalse(originalBook.spellbook.knows(8));
                assertEquals(originalBook.spellbook.bookmark, 3);
                checkNpcPoses(game);
                checkOpening(game);
                checkLighting(game);
                checkPartyInventory(game);
                checkScriptedGates(game);
                checkWallControls(game);
                checkFountains(game);
                checkWolfEncounter(game);
                checkDebrisMove(game);
                checkTeleportEggs(game);
                checkTrollEncounter(game);
                Chunk last = game.regions[11][11].chunks[15][15];
                ByteBuffer map = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(root.resolve("U7MAP")))
                        .order(ByteOrder.LITTLE_ENDIAN);
                assertEquals(last.id, map.getShort(192 * 192 * 2 - 2) & 0xffff);
                ByteBuffer chunks = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(root.resolve("U7CHUNKS")))
                        .order(ByteOrder.LITTLE_ENDIAN);
                int tile = chunks.getShort(last.id * 512 + 510) & 0xffff;
                assertEquals(last.shapes[15][15].shapeIndex, tile & 1023);
                assertEquals(last.shapes[15][15].frameIndex, (tile >> 10) & 31);
                ShapeRecord shape = game.records.get(721);
                original = shape.frame(0);
                reflected = shape.frame(32);
                assertNotNull(original.texture);
                assertNotNull(reflected.texture);
            } finally {
                game.dispose();
            }
            assertNull(original.texture);
            assertNull(reflected.texture);
            assertNull(original.bi);
            assertNull(reflected.bi);
        } finally {
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
            Gdx.graphics = graphics;
        }
    }

    private void checkTeleportEggs(GameData game) throws Exception {
        var map = new WorldCollision(game.regions, game.records);
        var world = new UsecodeWorld(game.regions, game.records);
        var sim = new NpcSimulation(map, NpcSchedules.load(game.staticDir.resolve("SCHEDULE.DAT")), world);
        var scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")), game.flags, world, map,
                (actor, session) -> {}, line -> {});
        ObjectEntry avatar = world.actor(-356);
        var motion = new ActorMotion(map, avatar);
        // Trinsic tree, cheat-room rune, frame-6 type-7 destination, and linked raised destination.
        int[][] trips = {{1049, 2267, 1, 1895, 1207, 0}, {1837, 1158, 1, 996, 2216, 0},
            {2104, 744, 0, 2151, 791, 0}, {2886, 2456, 1, 2918, 2360, 1}};
        for (int[] trip : trips) {
            assertTrue(motion.move(trip[0], trip[1], trip[2]));
            scripts.update(sim.elapsedSeconds(), 12);
            assertEquals(ActorMotion.x(avatar), trip[3], "Teleport from " + trip[0] + "," + trip[1]);
            assertEquals(ActorMotion.y(avatar), trip[4]);
            assertEquals(avatar.tz, trip[5]);
        }
        // Approach the Trinsic rune from the floor. The edge of the platform triggers first.
        assertTrue(motion.move(1837, 1161, 0));
        var player = new PlayerMovement(map, game.records.get(avatar.shapeIndex).get3dHeight(), avatar);
        var controls = new CombatControls(world, sim, player, map, message -> fail(message));
        controls.move(1837, 1159);
        for (int i = 0; i < 8 && controls.order(avatar) != null; i++) {
            controls.stepAvatar();
            scripts.update(i * .1, 12);
        }
        assertEquals(player.getX(), 996);
        assertEquals(player.getY(), 2216);
        assertNull(controls.order(avatar));
    }

    private void checkEncounterOverlay(GameData game, Skin skin, Stage stage) {
        boolean[] boarded = {false};
        GoToDialog dialog = new GoToDialog(game, skin, 100, 100, new int[]{722, 830, 11}, (x, y, z, board) -> {
            assertTrue(board);
            assertEquals(List.of(x, y, z), List.of(722, 830, 11));
            boarded[0] = true;
            return true;
        }, () -> {});
        try {
            dialog.open(stage);
            dialog.validate();
            Actor toggle = dialog.findActor("goto-encounters");
            Vector2 corner = toggle.localToStageCoordinates(new Vector2(toggle.getWidth(), 0));
            assertEquals(corner.x, stage.getWidth() - 12, 1f);
            assertTrue(corner.y >= 0 && corner.y < 48);
            assertNull(dialog.findActor("goto-encounter-overlay"));
            click(toggle);
            Actor overlay = dialog.findActor("goto-encounter-overlay");
            assertTrue(overlay.isVisible());
            assertFalse(overlay.isTouchable());
            Image image = dialog.findActor("goto-map-image");
            assertEquals(image.getDrawable().getMinWidth(), (float) GameData.MAP_TILE_WIDTH);
            assertEquals(image.getDrawable().getMinHeight(), (float) GameData.MAP_TILE_HEIGHT);
            float scale = image.getWidth() / image.getDrawable().getMinWidth();
            assertTrue(scale > 0);
            Batch batch = mock(Batch.class);
            overlay.draw(batch, 1);
            com.badlogic.gdx.graphics.Color green = new com.badlogic.gdx.graphics.Color(0x39ff14ff);
            verify(batch).setColor(green.r, green.g, green.b, 1f);
            verify(batch, atLeastOnce()).draw(game.whitePixel(),
                    Math.round(image.getX() + 449.5f * scale),
                    Math.round(image.getTop() - 827.5f * scale), 1, 1);
            click(toggle);
            assertFalse(overlay.isVisible());
            stage.getViewport().update(1456, 912, true);
            dialog.centerOn(stage);
            var map = dialog.<com.badlogic.gdx.scenes.scene2d.ui.WidgetGroup>findActor("goto-map");
            Actor cross = dialog.findActor("goto-map-target");
            assertEquals(map.getWidth(), 820f);
            assertEquals(map.getHeight(), 820f);
            float originalWidth = image.getWidth();
            InputEvent enter = new InputEvent();
            enter.setType(InputEvent.Type.enter);
            map.fire(enter);
            assertSame(stage.getScrollFocus(), map);
            assertTrue(stage.scrolled(0, -1));
            assertEquals(image.getWidth(), originalWidth * 2, .01f);
            assertEquals(cross.getX(), map.getWidth() / 2, .01f);
            assertEquals(cross.getY(), map.getHeight() / 2, .01f);
            stage.scrolled(0, -1);
            assertEquals(image.getWidth(), originalWidth * 4, .01f);
            stage.scrolled(0, -1);
            stage.scrolled(0, -1);
            assertEquals(image.getWidth(), originalWidth * 8, .01f);
            assertEquals(map.getWidth(), 820f);
            assertEquals(map.getHeight(), 820f);
            var field = dialog.<com.badlogic.gdx.scenes.scene2d.ui.TextField>findActor("goto-x");
            var yField = dialog.<com.badlogic.gdx.scenes.scene2d.ui.TextField>findActor("goto-y");
            field.setText("449");
            yField.setText("827");
            map.validate();
            click(toggle);
            overlay.draw(batch, 1);
            verify(batch, atLeastOnce()).draw(game.whitePixel(), 410, 410, 1, 1);
            click(toggle);
            float oldX = image.getX();
            var carpet = dialog.<com.badlogic.gdx.scenes.scene2d.ui.CheckBox>findActor("goto-cheat-magic-carpet");
            click(carpet);
            map.validate();
            assertNotEquals(image.getX(), oldX);
            assertEquals(cross.getX(), map.getWidth() / 2, .01f);
            assertEquals(cross.getY(), map.getHeight() / 2, .01f);
            click(map);
            assertEquals(field.getText(), "722");
            assertEquals(yField.getText(), "830");
            assertFalse(carpet.isChecked());
            stage.scrolled(0, 1);
            assertEquals(image.getWidth(), originalWidth * 4, .01f);
            stage.scrolled(0, 1);
            assertEquals(image.getWidth(), originalWidth * 2, .01f);
            click(dialog.findActor("goto-zoom-8"));
            assertEquals(image.getWidth(), originalWidth * 8, .01f);
            field.setText("0");
            yField.setText("3071");
            map.validate();
            assertEquals(cross.getX(), map.getWidth() / 2, .01f);
            assertEquals(cross.getY(), map.getHeight() / 2, .01f);
            click(map);
            assertEquals(field.getText(), "0");
            assertEquals(yField.getText(), "3071");
            click(dialog.findActor("goto-zoom-1"));
            assertEquals(image.getWidth(), originalWidth, .01f);
            click(carpet);
            field.setText("700");
            assertFalse(carpet.isChecked());
            click(carpet);
            click(dialog.findActor("goto-submit"));
            assertTrue(boarded[0]);
        } finally {
            dialog.dismiss();
        }
    }

    private static void click(Actor actor) {
        Vector2 p = actor.localToStageCoordinates(new Vector2(actor.getWidth() / 2, actor.getHeight() / 2));
        Actor target = actor.getStage().hit(p.x, p.y, true);
        assertTrue(target.isDescendantOf(actor), actor.getName());
        for (InputEvent.Type type : new InputEvent.Type[]{InputEvent.Type.touchDown, InputEvent.Type.touchUp}) {
            InputEvent event = new InputEvent();
            event.setType(type);
            event.setStageX(p.x);
            event.setStageY(p.y);
            event.setButton(0);
            target.fire(event);
        }
    }

    @Test
    public void startScreenOpensLoadBrowserAndWaitsForNewGame() throws Exception {
        Graphics graphics = Gdx.graphics;
        GL20 gl = Gdx.gl;
        GL20 gl20 = Gdx.gl20;
        com.badlogic.gdx.Files files = Gdx.files;
        com.badlogic.gdx.Application app = Gdx.app;
        com.badlogic.gdx.Input input = Gdx.input;
        try {
            Gdx.graphics = new MockGraphics();
            Gdx.gl = Gdx.gl20 = mock(GL20.class);
            Gdx.files = new HeadlessFiles();
            Gdx.app = mock(com.badlogic.gdx.Application.class);
            Gdx.input = mock(com.badlogic.gdx.Input.class);
            Skin skin = new FreeTypeSkin(Gdx.files.classpath("skin/uiskin.json"));
            com.badlogic.gdx.graphics.Texture splash = new com.badlogic.gdx.graphics.Texture(Gdx.files.classpath("data/splash.png"));
            Batch batch = mock(Batch.class);
            when(batch.getTransformMatrix()).thenReturn(new Matrix4());
            when(batch.getColor()).thenReturn(new com.badlogic.gdx.graphics.Color(1, 1, 1, 1));
            Stage stage = new Stage(new ScreenViewport(), batch);
            StartScreen.Start start = mock(StartScreen.Start.class);
            StartScreen menu = new StartScreen(start, GameDataLoader.STATIC_DIR, stage, skin, splash, "");
            Path directory = java.nio.file.Files.createTempDirectory("Ultima VII STATIC ");
            try (var f = new NpcSimulationTest.Fixture(10, 10, 15, NpcSimulationTest.timetable(new int[0][]))) {
                menu.show();
                verify(Gdx.input).setInputProcessor(stage);
                menu.resize(1456, 912);
                menu.render(0);
                Image background = stage.getRoot().findActor("start-splash");
                assertSame(((TextureRegionDrawable) background.getDrawable()).getRegion().getTexture(), splash);
                Label title = stage.getRoot().findActor("start-title");
                Label subtitle = stage.getRoot().findActor("start-subtitle");
                assertSame(title.getStyle().font, skin.getFont("splashTitle"));
                assertSame(subtitle.getStyle().font, skin.getFont("splashSubtitle"));
                assertSame(stage.getRoot().<Label>findActor("start-directory-label").getStyle().font, skin.getFont("medium24"));
                for (String id : List.of("start-new-game", "load-existing-game")) {
                    assertSame(stage.getRoot().<TextButton>findActor(id).getStyle().font, skin.getFont("medium24"));
                }
                assertTrue(title.getX() >= 510 && title.getRight() <= 1370, "Keep the Guardian's face clear");
                assertTrue(subtitle.getTop() < title.getY() && subtitle.getY() > splash.getHeight() - 255,
                        "Keep the subtitle between the title and the ruins");
                checkMenuFrame(stage, "start-message");
                GameMusic music = mock(GameMusic.class);
                when(music.volume()).thenReturn(.2f);
                when(music.effectsVolume()).thenReturn(.8f);
                Runnable preview = mock(Runnable.class);
                var control = GameScreen.bottomControls(skin, music, preview);
                stage.addActor(control);
                menu.render(0);
                com.badlogic.gdx.scenes.scene2d.ui.Slider slider = control.findActor("music-volume");
                com.badlogic.gdx.scenes.scene2d.ui.Slider effects = control.findActor("effects-volume");
                assertEquals(effects.getValue(), 80f);
                assertNull(control.findActor("pause-combat"));
                assertNull(control.findActor("pause-injury"));
                menu.resize(1024, 768);
                menu.render(0);
                assertTrue(slider.getX() >= 302);
                assertEquals(slider.getX(), effects.getX());
                assertTrue(slider.getY() >= effects.getTop());
                assertTrue(slider.getTop() <= 80);
                assertEquals(effects.getRight(), stage.getWidth() - 24);
                menu.resize(1456, 912);
                menu.render(0);
                assertEquals(slider.getRight(), stage.getWidth() - 24);
                assertEquals(slider.getRight(), effects.getRight());
                assertNull(control.hit(100, 100, true));
                assertEquals(slider.getValue(), 20f);
                slider.setValue(0);
                verify(music).setVolume(0f);
                assertEquals(effects.getValue(), 80f);
                effects.setValue(45);
                verify(music).setEffectsVolume(.45f);
                assertEquals(slider.getValue(), 0f);
                verifyNoInteractions(preview);
                click(effects);
                verify(preview).run();
                slider.setValue(65);
                verify(music).setVolume(.65f);
                control.remove();
                checkStats(stage, skin);
                com.badlogic.gdx.scenes.scene2d.ui.TextField location = stage.getRoot().findActor("start-static-directory");
                assertEquals(location.getText(), GameDataLoader.STATIC_DIR.toString());
                Label message = stage.getRoot().findActor("start-message");
                location.setText("");
                click(stage.getRoot().findActor("start-new-game"));
                assertSame(stage.getKeyboardFocus(), location);
                location.setText(directory.toString());
                click(stage.getRoot().findActor("load-existing-game"));
                assertNull(stage.getRoot().findActor("save-browser"));
                assertTrue(message.getText().toString().contains("INITGAME.DAT"));
                menu.render(0);
                checkMenuFrame(stage, "start-message");
                assertTrue(message.getPrefHeight() <= message.getHeight(), "Directory notice must fit");
                java.nio.file.Files.createFile(directory.resolve("INITGAME.DAT"));
                click(stage.getRoot().findActor("load-existing-game"));
                menu.render(0);
                assertNotNull(stage.getRoot().findActor("save-browser"));
                assertNull(stage.getRoot().findActor("save-write"), "The title screen only loads games");
                assertNull(stage.getRoot().findActor("save-name"));
                click(stage.getRoot().findActor("save-back"));
                assertNull(stage.getRoot().findActor("save-browser"));
                menu.resize(800, 600);
                menu.render(0);
                SaveGameDialog.Save writer = mock(SaveGameDialog.Save.class);
                SaveGameDialog browser = new SaveGameDialog(stage, skin, path -> fail(), writer, null, true, () -> {});
                menu.render(0);
                assertEquals(browser.getWidth(), 800f);
                assertEquals(browser.getHeight(), 600f);
                click(browser.findActor("save-slot-1"));
                com.badlogic.gdx.scenes.scene2d.ui.TextField field = browser.findActor("save-name");
                field.setText("Trinsic");
                click(browser.findActor("save-slot-1"));
                assertEquals(field.getText(), "Trinsic", "Reselecting the same slot keeps the edit");
                click(browser.findActor("save-write"));
                if (java.nio.file.Files.exists(SaveGame.slot(1))) {
                    verifyNoInteractions(writer);
                    assertTrue(field.isDisabled());
                    click(browser.findActor("save-cancel"));
                    assertFalse(field.isDisabled());
                    verifyNoInteractions(writer);
                    click(browser.findActor("save-write"));
                    click(browser.findActor("save-confirm"));
                }
                verify(writer).write(SaveGame.slot(1), "Trinsic");
                assertNull(browser.getStage());
                verifyNoInteractions(start);
                click(stage.getRoot().findActor("start-new-game"));
                menu.render(0);
                assertTrue(message.getText().toString().contains("Loading"));
                menu.render(0);
                verify(start).open(directory, null);
                menu.dispose();

                Stage nextStage = new Stage(new ScreenViewport(), batch);
                StartScreen returned = new StartScreen(start, directory, nextStage, skin, splash, "Britannia is saved.");
                try {
                    Label nextTitle = nextStage.getRoot().findActor("start-title");
                    assertSame(nextTitle.getStyle().font, title.getStyle().font);
                    assertEquals(nextStage.getRoot().<Label>findActor("start-message").getText().toString(), "Britannia is saved.");
                } finally {
                    returned.dispose();
                }
                Stage unlocked = new Stage(new ScreenViewport(), batch);
                Path[] replayed = {null};
                StartScreen replay = new StartScreen(start, directory, unlocked, skin, splash, "", root -> replayed[0] = root);
                try {
                    for (int[] size : new int[][]{{1456, 912}, {1024, 768}, {800, 600}}) {
                        replay.resize(size[0], size[1]);
                        replay.render(0);
                        checkMenuFrame(unlocked, "start-replay");
                    }
                    doAnswer(call -> { call.<Runnable>getArgument(0).run(); return null; })
                            .when(Gdx.app).postRunnable(any(Runnable.class));
                    click(unlocked.getRoot().findActor("start-replay"));
                    assertEquals(replayed[0], directory);
                } finally {
                    replay.dispose();
                }
            } finally {
                java.nio.file.Files.deleteIfExists(directory.resolve("INITGAME.DAT"));
                java.nio.file.Files.deleteIfExists(directory);
                skin.dispose();
                splash.dispose();
            }
        } finally {
            Gdx.graphics = graphics;
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
            Gdx.files = files;
            Gdx.app = app;
            Gdx.input = input;
        }
    }

    private void checkStats(Stage stage, Skin skin) {
        try (var f = new NpcSimulationTest.Fixture(10, 10, 15, NpcSimulationTest.timetable(new int[0][]))) {
            f.world.intrinsic(0x1e, new Object[]{f.npc}, f.npc);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 3, -6}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.npc, 8, 200}, f.npc);
            f.world.setFlag(f.npc, 1, true);
            f.world.setFlag(f.npc, 3, true);
            f.world.setFlag(f.npc, 8, true);
            Runnable close = mock(Runnable.class);
            var stats = new StatsDialog(skin, f.world, id -> null, close);
            stats.show(stage, null);
            stats.fit(stage);
            assertEquals(stats.getWidth(), stage.getWidth());
            assertEquals(stats.getHeight(), stage.getHeight());
            assertNull(stats.findActor("stats-next"));
            assertNull(stats.findActor("stats-close"));
            Label avatar = stats.findActor("stats-name-0");
            Label companion = stats.findActor("stats-name-1");
            assertEquals(avatar.getText().toString(), "Avatar");
            assertEquals(companion.getText().toString(), "Test");
            assertTrue(avatar.localToStageCoordinates(new Vector2()).x < companion.localToStageCoordinates(new Vector2()).x);
            Label hp = stats.findActor("stats-Health-0");
            Label otherHp = stats.findActor("stats-Health-1");
            assertEquals(hp.getText().toString(), "12 / 18");
            assertEquals(otherHp.getText().toString(), "18 / 18");
            assertEquals(hp.getY(), otherHp.getY());
            assertTrue(hp.getWidth() <= 150 && otherHp.getWidth() <= 150);
            assertEquals(otherHp.getX() - hp.getRight(), 2f);
            assertEquals(stats.<Label>findActor("stats-Strength-1").getText().toString(), "15");
            assertEquals(stats.<Label>findActor("stats-Combat-1").getText().toString(), "1");
            assertEquals(stats.<Label>findActor("stats-Experience-1").getText().toString(), "100 / 200");
            assertEquals(stats.<com.badlogic.gdx.scenes.scene2d.ui.ProgressBar>findActor("stats-xp-1").getPercent(), 0f);
            assertEquals(stats.<Label>findActor("stats-Level-1").getText().toString(), "2");
            assertEquals(stats.<Label>findActor("stats-Training Points-1").getText().toString(), "3");
            assertTrue(stats.<Label>findActor("stats-Conditions-1").getText().toString().contains("Poisoned"));
            com.badlogic.gdx.scenes.scene2d.ui.SelectBox<String> mode = stats.findActor("stats-mode-1");
            mode.setSelectedIndex(CombatAI.PROTECT);
            assertEquals(f.npc.npc.attackMode, CombatAI.PROTECT);
            click(stats.findActor("stats-aid-1"));
            assertTrue(f.npc.npc.autoAid);
            verify(close, never()).run();
            click(otherHp);
            verify(close).run();
            stats.hide(null);

            Runnable onClose = mock(Runnable.class);
            stats = new StatsDialog(skin, f.world, id -> null, onClose);
            stats.show(stage, null);
            stats.fit(stage);
            assertNull(stats.findActor("stats-dismiss-0"));
            click(stats.findActor("stats-dismiss-1"));
            verify(onClose, never()).run();
            assertNull(stats.findActor("stats-dismiss-1"));
            assertNotNull(stats.findActor("stats-name-0"));
            assertEquals(f.world.partyMembers(), List.of(f.avatar));
            stats.hide(null);

            for (int i = 2; i < 8; i++) f.person(i, 10 + i, 10, 15);
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            for (int i = 1; i < 8; i++) world.intrinsic(0x1e, new Object[]{-i}, f.avatar);
            world.intrinsic(0x21, new Object[]{f.avatar, 8, 1160}, f.avatar);
            world.intrinsic(0x21, new Object[]{-7, 8, 2000000}, f.avatar);
            stats = new StatsDialog(skin, world, id -> null, close);
            stats.show(stage, null);
            assertEquals(stats.<Label>findActor("stats-Experience-0").getText().toString(), "580 / 800");
            assertEquals(stats.<com.badlogic.gdx.scenes.scene2d.ui.ProgressBar>findActor("stats-xp-0").getPercent(), .45f, .001f);
            assertEquals(stats.<com.badlogic.gdx.scenes.scene2d.ui.ProgressBar>findActor("stats-xp-7").getPercent(), 1f);
            for (int width : new int[]{1024, 1456}) {
                stage.getViewport().update(width, width == 1024 ? 768 : 912, true);
                stats.fit(stage);
                var grid = stats.<com.badlogic.gdx.scenes.scene2d.ui.ScrollPane>findActor("stats-grid");
                assertEquals(grid.getMaxX(), 0f, "Party should fit at " + width);
                assertEquals(grid.getMaxY(), 0f);
                for (int i = 0; i < 8; i++) {
                    assertTrue(stats.findActor("stats-xp-" + i).getWidth() >= 80);
                    assertTrue(stats.findActor("stats-Health-" + i).getWidth() <= 150);
                }
                Label last = stats.findActor("stats-Conditions-7");
                Vector2 bottom = last.localToStageCoordinates(new Vector2());
                assertTrue(bottom.y >= 0 && bottom.y < 60, "Bottom row at " + bottom);
                assertTrue(bottom.x + last.getWidth() <= width);
            }
            click(stats.findActor("stats-dismiss-3"));
            click(stats.findActor("stats-dismiss-7"));
            assertNull(stats.findActor("stats-dismiss-3"));
            assertNull(stats.findActor("stats-dismiss-7"));
            assertNotNull(stats.findActor("stats-dismiss-4"));
            assertEquals(world.partyMembers().size(), 6);
            stats.hide(null);
        }
    }

    @Test
    public void clockRollsOverAtNoonAndMidnight() {
        assertEquals(GameScreen.clockText(359, WorldWeather.CLEAR), "5:59 AM");
        assertEquals(GameScreen.clockText(720, WorldWeather.CLEAR), "12:00 PM");
        assertEquals(GameScreen.clockText(1439, WorldWeather.CLEAR), "11:59 PM");
        assertEquals(GameScreen.clockText(1440, WorldWeather.CLEAR), "12:00 AM");
    }

    @Test
    public void clockShowsActiveWeatherBesideTheTime() {
        String[] labels = {"Snow", "Storm", "Magical sparkles", "Fog", "Overcast", "Clouds"};
        for (int type = 1; type <= labels.length; type++) {
            assertEquals(GameScreen.clockText(720, type), "12:00 PM   |   " + labels[type - 1]);
        }
    }

    private void checkLighting(GameData game) throws Exception {
        WorldWeather weather = new WorldWeather();
        int[] colors = new int[256];
        for (int[] entry : new int[][]{{0, Palette.NIGHT}, {5, Palette.DAWN}, {6, Palette.DAY},
                {19, Palette.DAY}, {20, Palette.DAWN}, {21, Palette.NIGHT}}) {
            weather.colors(game.palettes, colors, entry[0] * 60, 0, false, false, 0);
            for (int i = 0; i < 255; i++) assertEquals(colors[i], game.palettes.get(entry[1]).rgb(i));
        }
        weather.colors(game.palettes, colors, 720, 0, true, true, 0);
        assertEquals(colors[33], game.palettes.get(Palette.NIGHT).rgb(33));
        weather.colors(game.palettes, colors, 330, 0, false, false, 0);
        for (int i = 0; i < 255; i++) {
            int dawn = game.palettes.get(Palette.DAWN).rgb(i);
            int day = game.dayPalette().rgb(i);
            assertEquals(colors[i], ((dawn >>> 1) + (day >>> 1)) | 255);
        }
        U7MapRenderer renderer = new U7MapRenderer(game, 2, mock(Batch.class));
        try {
            renderer.setView(new Matrix4(), (1076 * 8 - 192) * 2, ((3072 - 2214) * 8 - 192) * 2, 768, 768);
            renderer.render();
            byte[] original = SaveGameDialog.screenshot(renderer);
            renderer.setAtmosphere(weather, 720, 0);
            renderer.render();
            assertEquals(SaveGameDialog.screenshot(renderer), original, "Noon retains the original map colors");
            renderer.setAtmosphere(weather, 1380, 0);
            renderer.render();
            assertFalse(java.util.Arrays.equals(SaveGameDialog.screenshot(renderer), original));
            checkTorch(game, renderer);
            weather.set(WorldWeather.STORM, 15, 720, null);
            renderer.setAtmosphere(weather, 720, 0);
            renderer.render();
            byte[] storm = SaveGameDialog.screenshot(renderer);
            renderer.setAtmosphere(weather, 720, .2);
            renderer.render();
            assertFalse(java.util.Arrays.equals(SaveGameDialog.screenshot(renderer), storm), "Rain moves");
        } finally {
            renderer.dispose();
        }
    }

    private void checkTorch(GameData game, U7MapRenderer renderer) throws Exception {
        UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
        ObjectEntry avatar = world.actor(-356);
        Inventory inventory = new Inventory(game.records, avatar);
        byte[] flags = game.flags.clone();
        flags[0x3b] = 1;
        UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")),
                flags, world, new WorldCollision(game.regions, game.records),
                (actor, session) -> fail("Unexpected torch dialogue"), line -> assertEquals(line, "Spent torch dropped."));
        renderer.setObserver(ActorMotion.x(avatar), ActorMotion.y(avatar), avatar.tz);
        renderer.render();
        byte[] dark = SaveGameDialog.screenshot(renderer);
        ObjectEntry torch = inventory.create(Inventory.TORCH, 2, 0);
        assertTrue(inventory.transfer(torch, avatar));
        scripts.useTorch(inventory, torch);
        assertTrue(Inventory.inHand(torch));
        assertEquals(torch.shapeIndex, Inventory.LIT_TORCH);
        renderer.render();
        assertFalse(java.util.Arrays.equals(SaveGameDialog.screenshot(renderer), dark));
        assertNull(inventory.unready(torch));
        renderer.render();
        assertEquals(SaveGameDialog.screenshot(renderer), dark);
        scripts.useTorch(inventory, torch);
        scripts.update(6, 12);
        assertEquals(torch.shapeIndex, Inventory.TORCH);
        assertEquals(torch.quality, 2, "Extinguished torches retain fuel");
        scripts.useTorch(inventory, torch);
        scripts.update(11, 12);
        assertEquals(torch.quality, 1);
        scripts.update(16, 12);
        assertEquals(torch.shapeIndex, Inventory.TORCH);
        assertEquals(torch.quality, 255);
        assertNull(torch.owner);
        assertNotNull(torch.currentChunk);
        scripts.useTorch(inventory, torch);
        assertEquals(torch.shapeIndex, Inventory.TORCH);
        Inventory.detach(torch);
    }

    private static void checkMenuFrame(Stage stage, String footer) {
        Image background = stage.getRoot().findActor("start-splash");
        for (String name : List.of("start-directory-label", "start-static-directory", "start-new-game",
                "load-existing-game", footer)) {
            Actor control = stage.getRoot().findActor(name);
            Vector2 lower = control.localToActorCoordinates(background, new Vector2());
            Vector2 upper = control.localToActorCoordinates(background, new Vector2(control.getWidth(), control.getHeight()));
            assertTrue(lower.x >= 848 && upper.x <= 1180, name + " horizontal bounds " + lower + upper);
            assertTrue(lower.y >= background.getHeight() - 841 && upper.y <= background.getHeight() - 695,
                    name + " vertical bounds " + lower + upper);
        }
    }

    private void checkOpening(GameData game) throws Exception {
        UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
        WorldCollision map = new WorldCollision(game.regions, game.records);
        NpcSimulation sim = new NpcSimulation(map, NpcSchedules.load(game.staticDir.resolve("SCHEDULE.DAT")), world);
        ObjectEntry avatar = world.actor(-356), mayor = world.actor(-12);
        List<String> speech = new java.util.ArrayList<>();
        ObjectEntry[] speaker = new ObjectEntry[1];
        Usecode.Session[] pending = new Usecode.Session[1];
        UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")),
                game.flags, world, map, (caller, session) -> {
                    speaker[0] = caller;
                    pending[0] = session;
                }, speech::add);
        sim.pauseWhen(() -> pending[0] != null);
        assertTrue(avatar.hidden);
        int start = ActorMotion.x(mayor);
        boolean approaching = false;
        for (int n = 0; n < 650; n++) {
            sim.act(.1f);
            approaching |= sim.scheduleType(mayor) == 3;
            Usecode.Session session = pending[0];
            if (session == null) continue;
            int time = sim.gameMinutes();
            for (int i = 0; i < 60; i++) sim.act(.1f);
            assertEquals(sim.gameMinutes(), time);
            for (int i = 0; i < 60 && session.waiting() == Usecode.Wait.TEXT; i++) session.advance();
            if (session.waiting() == Usecode.Wait.CHOICE) break;
            assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
            pending[0] = null;
        }
        assertTrue(speech.stream().anyMatch(line -> line.startsWith("Iolo:")), speech.toString());
        assertTrue(speech.stream().anyMatch(line -> line.startsWith("Petre:")), speech.toString());
        assertFalse(avatar.hidden);
        assertEquals(game.flags[0x3b], 1);
        assertTrue(world.isParty(world.actor(-1)));
        assertTrue(approaching && ActorMotion.x(mayor) > start);
        assertEquals(game.flags[76], 1);
        assertNotNull(pending[0]);
        assertSame(speaker[0], mayor);
        assertEquals(pending[0].choices().size(), 2);
        assertTrue(pending[0].choices().containsAll(List.of("Yes", "No")));
        pending[0] = null;
        checkSave(game, world, sim, scripts);
    }

    private void checkDebrisMove(GameData game) {
        WorldCollision map = new WorldCollision(game.regions, game.records);
        ObjectEntry avatar = new UsecodeWorld(game.regions, game.records).actor(-356);
        assertTrue(new ActorMotion(map, avatar).move(853, 1882, 0));
        ObjectEntry debris = map.chunkAt(849 / 16, 1882 / 16).objects.stream()
                .filter(o -> o.shapeIndex == 201 && ActorMotion.x(o) == 849 && ActorMotion.y(o) == 1882)
                .findFirst().orElseThrow();
        Inventory inventory = new Inventory(game.records, avatar);
        assertTrue(inventory.canGrab(debris, map));
        assertNull(inventory.moveOnMap(debris, map, 851, 1882, 0));
        assertEquals(ActorMotion.x(debris), 851);
        assertEquals(ActorMotion.y(debris), 1882);
        assertEquals(debris.tz, 0);
    }

    private void checkTrollEncounter(GameData game) throws Exception {
        WorldCollision map = new WorldCollision(game.regions, game.records);
        UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
        UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")),
                game.flags, world, map, (actor, session) -> fail("Unexpected dialogue"), line -> fail(line));
        ObjectEntry egg = map.chunkAt(449 / 16, 827 / 16).objects.stream()
                .filter(o -> o.egg != null && o.egg.type() == 1 && ActorMotion.x(o) == 449 && ActorMotion.y(o) == 827)
                .findFirst().orElseThrow();
        assertEquals(egg.egg.typeWord, 1);
        assertEquals(egg.egg.probability, 45);
        assertEquals(egg.egg.data2 & 1023, 533);
        assertEquals((egg.egg.data1 & 255) >> 2, 3);

        // 30 N, 48 W. Force rolls 46 and 45 without altering the encounter data.
        ObjectEntry avatar = world.actor(-356);
        ActorMotion traveler = new ActorMotion(map, avatar);
        int[] roll = {46};
        EggActivation eggs = new EggActivation(map, scripts, world.encounters(map), new java.util.Random() {
            @Override public int nextInt(int bound) {
                assertEquals(bound, 100);
                return roll[0] - 1;
            }
        });
        assertTrue(traveler.move(453, 834, 0));
        eggs.update(avatar, true, 12, false);
        assertTrue((egg.egg.typeWord & EggActivation.HATCHED) != 0);
        assertFalse(world.actors().stream().anyMatch(o -> o.npc.spawnEgg == egg));
        roll[0] = 45;
        // Outside the activation square but still inside the chunk cache.
        assertTrue(traveler.move(495, 834, 0));
        eggs.update(avatar, true, 12, false);
        assertTrue(traveler.move(453, 834, 0));
        eggs.update(avatar, true, 12, false);
        assertFalse(world.actors().stream().anyMatch(o -> o.npc.spawnEgg == egg));
        // Chunk 31 is the first eastern chunk outside the cache of chunk 28.
        assertTrue(traveler.move(496, 834, 0));
        eggs.update(avatar, true, 12, false);
        assertEquals(egg.egg.typeWord, 1);
        assertTrue(traveler.move(453, 834, 0));
        eggs.update(avatar, true, 12, false);
        long trolls = world.actors().stream().filter(o -> o.npc.spawnEgg == egg && o.shapeIndex == 533
                && o.currentChunk != null && !o.hidden).count();
        assertTrue(trolls >= 1 && trolls <= 3, "Expected one to three visible trolls, got " + trolls);
    }

    private void checkWolfEncounter(GameData game) throws Exception {
        WorldCollision map = new WorldCollision(game.regions, game.records);
        UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
        NpcSchedules schedules = NpcSchedules.load(game.staticDir.resolve("SCHEDULE.DAT"));
        NpcSimulation sim = new NpcSimulation(map, schedules, world);
        Usecode code = new Usecode(game.staticDir.resolve("USECODE"));
        UsecodeScheduler scripts = new UsecodeScheduler(code, game.flags, world, map,
                (actor, session) -> fail("Unexpected wolf dialogue"), line -> fail(line));
        ObjectEntry egg = map.chunkAt(1071 / 16, 2373 / 16).objects.stream()
                .filter(o -> o.egg != null && o.egg.type() == 1 && (o.egg.data2 & 1023) == 537)
                .findFirst().orElseThrow();
        assertEquals(egg.egg.probability, 65);
        // Force the probability roll to succeed without changing the original pack size.
        egg.egg = new GameData.EggData(egg.egg.typeWord, 100, egg.egg.data1, egg.egg.data2);
        ActorMotion avatar = new ActorMotion(map, world.actor(-356));
        assertTrue(avatar.move(1071, 2360, 0));
        sim.act(.05f);
        List<ObjectEntry> pack = new java.util.ArrayList<>();
        for (ObjectEntry actor : world.actors()) if (actor.npc.spawnEgg == egg) pack.add(actor);
        assertTrue(pack.size() >= 1 && pack.size() <= 3);
        java.util.Set<String> tiles = new java.util.HashSet<>();
        for (ObjectEntry wolf : pack) {
            assertEquals(wolf.shapeIndex, 537);
            assertEquals(sim.scheduleType(wolf), NpcSimulation.COMBAT);
            assertEquals(world.intrinsic(0x3c, new Object[]{wolf}, wolf), 2);
            int[] stats = world.actorProperties(wolf);
            assertTrue(stats[0] >= 9 && stats[0] <= 17);
            assertEquals(stats[3], stats[0]);
            assertTrue(tiles.add(ActorMotion.x(wolf) + "," + ActorMotion.y(wolf)));
        }
        ObjectEntry wolf = pack.get(0);
        int x = ActorMotion.x(wolf), y = ActorMotion.y(wolf);
        boolean moved = false;
        // Stop once movement is verified, before random combat can end the encounter.
        for (int i = 0; i < 160 && !moved; i++) {
            sim.act(.05f);
            moved |= ActorMotion.x(wolf) != x || ActorMotion.y(wolf) != y;
        }
        assertTrue(moved, "A wolf should roam near its encounter");
        ObjectEntry fighter = world.actor(-356);
        int xpBefore = world.actorProperties(fighter)[8];
        // Other nearby creatures may already have wounded the wolf during pursuit.
        int remaining = world.health(wolf);
        assertTrue(remaining > 0);
        assertEquals(world.applyCombatDamage(fighter, wolf, remaining), remaining);
        int[] rewarded = world.actorProperties(fighter);
        assertTrue(rewarded[8] > xpBefore);
        assertTrue(world.asleep(wolf));
        Path file = java.nio.file.Files.createTempFile("wolf-encounter", ".u7save");
        try {
            world.setFlag(fighter, StatusEffects.CURSE, true);
            world.setFlag(fighter, StatusEffects.POISON, true);
            world.effects.update(1.25);
            SaveGame.capture(game, world, sim, scripts, "Wolves", null).write(file);
            SaveGame loaded = SaveGame.read(file);
            GameData copy = GameDataLoader.savedGame(game.staticDir, loaded);
            try {
                WorldCollision terrain = new WorldCollision(copy.regions, copy.records);
                UsecodeWorld next = new UsecodeWorld(copy.regions, copy.records);
                NpcSimulation clock = new NpcSimulation(terrain, schedules, next);
                UsecodeScheduler resumed = new UsecodeScheduler(code, copy.flags, next, terrain,
                        (actor, session) -> fail("Unexpected dialogue"), line -> fail(line));
                loaded.restore(next, clock, resumed);
                StatusEffects.Timers timers = next.effects.snapshot(next.actor(-356));
                assertEquals(timers.remaining, world.effects.snapshot(fighter).remaining);
                assertEquals(timers.poisonIn, 3.75, .001);
                assertEquals(next.actorProperties(next.actor(-356))[8], rewarded[8]);
                assertEquals(next.actorProperties(next.actor(-356))[7], rewarded[7]);
                ObjectEntry restored = next.actor(-wolf.npc.id);
                assertSame(restored.npc.spawnEgg, loaded.object(egg.objectId));
                assertEquals(next.actorProperties(restored), world.actorProperties(wolf));
                assertTrue(next.asleep(restored));
                assertEquals(clock.wakeAt(restored), sim.wakeAt(wolf), .001);
                assertEquals(ActorMotion.x(restored), ActorMotion.x(wolf));
                assertEquals(ActorMotion.y(restored), ActorMotion.y(wolf));
                clock.act(.05f);
                assertEquals(next.actors().size(), world.actors().size());
                ActorMotion traveler = new ActorMotion(terrain, next.actor(-356));
                assertTrue(traveler.move(1071, 2300, 0));
                clock.act(.05f);
                assertNull(restored.currentChunk);
                assertNull(clock.state(restored));
                assertFalse(next.actors().stream().anyMatch(o -> o == restored));
                assertEquals(restored.npc.spawnEgg.egg.typeWord & EggActivation.HATCHED, 0);
                // Reuse this cleared encounter to exercise the original drake equipment and corpse.
                ObjectEntry source = restored.npc.spawnEgg;
                source.egg = new GameData.EggData(source.egg.typeWord, 100, (source.egg.data1 & 0xff03) | 4, 505);
                assertTrue(traveler.move(1071, 2360, 0));
                clock.act(.05f);
                ObjectEntry drake = next.actors().stream().filter(o -> o.npc.spawnEgg == source).findFirst().orElseThrow();
                assertEquals(drake.shapeIndex, 505);
                assertTrue(drake.contents.stream().anyMatch(i -> i.shapeIndex == 857));
                assertEquals(next.combatStats(drake, 6).shot.sprite, 857);
                var inventory = new Inventory(copy.records, next.actor(-356));
                ObjectEntry bag = inventory.create(802, 0, 0);
                assertTrue(inventory.transfer(bag, drake));
                assertTrue(inventory.add(bag, 3, 644, 0, 0));
                bag.inventorySlot = Equipment.Slot.HAND.id;
                int dx = ActorMotion.x(drake), dy = ActorMotion.y(drake);
                int lift = terrain.findWalkingLift(dx, dy, drake.tz, 3, drake);
                next.applyCombatDamage(drake, 200);
                assertTrue(drake.hidden && drake.contents.isEmpty());
                ObjectEntry body = drake.body;
                assertEquals(body.shapeIndex, 778);
                assertEquals(body.frameIndex & 31, 8);
                assertFalse(body.contents.stream().anyMatch(i -> i.shapeIndex == 857));
                assertTrue(inventory.container(body));
                assertSame(bag.owner, body);
                assertEquals(bag.inventorySlot, -1);
                assertEquals(terrain.findWalkingLift(dx, dy, drake.tz, 3), lift);
                assertEquals(next.applyCombatDamage(drake, 1), 0);
                ObjectEntry coins = bag.contents.get(0);
                assertTrue(inventory.transfer(coins, next.actor(-356)));
                SaveGame.capture(copy, next, clock, resumed, "Loot", null).write(file);
                SaveGame loot = SaveGame.read(file);
                GameData after = GameDataLoader.savedGame(copy.staticDir, loot);
                try {
                    assertNull(clock.state(drake));
                    assertNull(drake.currentChunk);
                    assertFalse(loot.world.actors.stream().anyMatch(a -> a.spawnEgg == source.objectId));
                    assertTrue((loot.object(source.objectId).egg.typeWord & EggActivation.HATCHED) != 0);
                    ObjectEntry savedBody = loot.object(body.objectId);
                    assertTrue(savedBody.corpse);
                    assertSame(loot.object(bag.objectId).owner, savedBody);
                    assertTrue(loot.object(bag.objectId).contents.isEmpty());
                    assertEquals(loot.object(coins.objectId).owner.npc.id, 0);
                    assertEquals(savedBody.contents.size(), body.contents.size());
                } finally {
                    after.dispose();
                }
            } finally {
                copy.dispose();
            }
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    private void checkFountains(GameData game) throws Exception {
        WorldCollision map = new WorldCollision(game.regions, game.records);
        UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
        new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")), game.flags,
                world, map, (actor, session) -> fail("Unexpected dialogue"), line -> fail(line));
        ObjectEntry avatar = world.actor(-356), iolo = world.actor(-1);
        ObjectEntry[] pools = new ObjectEntry[9];
        for (var row : game.regions) for (var region : row) for (var chunks : region.chunks) for (Chunk c : chunks)
            for (ObjectEntry o : c.objects) if (UsecodeWorld.isFountain(o)) pools[o.quality] = o;
        for (ObjectEntry pool : pools) {
            assertNotNull(pool);
            boolean reachable = false;
            int x = ActorMotion.x(pool), y = ActorMotion.y(pool);
            for (int dy = -6; dy <= 6 && !reachable; dy++) {
                for (int dx = -6; dx <= 6 && !reachable; dx++) {
                    int lift = map.findWalkingLift(x + dx, y + dy, pool.tz, 4, avatar);
                    if (lift >= 0 && new ActorMotion(map, avatar).move(x + dx, y + dy, lift)) {
                        reachable = map.canReach(avatar, pool);
                    }
                }
            }
            assertTrue(reachable, "Fountain at " + x + ", " + y);
        }
        assertEquals(world.useFountain(pools[0], avatar), "Nothing happens.");
        for (int[] effect : new int[][]{{1, 1, 1}, {5, 1, 0}, {4, 8, 1}, {3, 8, 0}, {6, 9, 1}, {8, 0, 1}}) {
            String message = world.useFountain(pools[effect[0]], iolo);
            assertEquals(world.intrinsic(0x88, new Object[]{iolo, effect[1]}, iolo), effect[2], message);
        }
        assertEquals(world.intrinsic(0x88, new Object[]{avatar, 0}, avatar), 0);
        for (ObjectEntry actor : new ObjectEntry[]{avatar, iolo}) {
            int max = (int) world.intrinsic(0x20, new Object[]{actor, 0}, actor);
            int hp = (int) world.intrinsic(0x20, new Object[]{actor, 3}, actor);
            world.intrinsic(0x21, new Object[]{actor, 3, max - hp - 2}, actor);
            assertTrue(world.useFountain(pools[2], actor).contains("recovers 2 health"));
            assertEquals(world.intrinsic(0x20, new Object[]{actor, 3}, actor), max);
            assertTrue(world.useFountain(pools[2], actor).contains("already at full health"));
        }
        world.useFountain(pools[7], avatar);
        int[] colors = new int[256];
        for (int offset : new int[]{0, 5}) {
            world.weather.colors(game.palettes, colors, world.gameMinutes() + offset, 0, true, true, 0);
            Palette expected = game.palettes.get(offset == 0 ? Palette.SPELL : Palette.NIGHT);
            for (int i = 0; i < 255; i++) assertEquals(colors[i], expected.rgb(i));
        }
    }

    private void checkWallControls(GameData game) throws Exception {
        WorldCollision map = new WorldCollision(game.regions, game.records);
        UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
        ObjectEntry avatar = world.actor(-356);
        UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")), game.flags,
                world, map, (actor, session) -> fail("Unexpected dialogue"), line -> fail(line));
        double time = 0;
        // Control shape, x, y, initial door shape, toggled shape, then linked door coordinates.
        for (int[] pair : new int[][]{
            {788, 761, 869, 303, 936, 758, 873},
            {788, 869, 790, 303, 936, 876, 795, 876, 791},
            {787, 417, 299, 845, 828, 430, 303}
        }) {
            ObjectEntry control = map.chunkAt(pair[1] / 16, pair[2] / 16).objects.stream()
                    .filter(o -> o.shapeIndex == pair[0] && ActorMotion.x(o) == pair[1] && ActorMotion.y(o) == pair[2])
                    .findFirst().orElseThrow();
            assertFalse(scripts.activateWallControl(control), "Distant control");
            List<ObjectEntry> linked = new java.util.ArrayList<>();
            for (int i = 5; i < pair.length; i += 2) {
                int x = pair[i], y = pair[i + 1];
                linked.add(map.chunkAt(x / 16, y / 16).objects.stream()
                        .filter(o -> o.shapeIndex == pair[3] && ActorMotion.x(o) == x && ActorMotion.y(o) == y)
                        .findFirst().orElseThrow());
            }
            boolean east = control.frameIndex == 2;
            assertTrue(new ActorMotion(map, avatar).move(pair[1] + (east ? 1 : 0), pair[2] + (east ? 0 : 1), 0));
            assertTrue(map.canReachControl(avatar, control));
            int frame = control.frameIndex;
            for (int expected : new int[]{pair[4], pair[3]}) {
                assertTrue(scripts.activateWallControl(control));
                for (int tick = 0; tick < 20; tick++) scripts.update(time += .11, 12);
                for (ObjectEntry door : linked) assertEquals(door.shapeIndex, expected, "Control " + pair[0]);
                assertEquals(control.frameIndex, expected == pair[3] ? frame : frame ^ 1);
            }
        }
    }

    private void checkScriptedGates(GameData game) throws Exception {
        WorldCollision map = new WorldCollision(game.regions, game.records);
        UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
        ObjectEntry avatar = world.actor(-356);
        Usecode code = new Usecode(game.staticDir.resolve("USECODE"));
        UsecodeScheduler scripts = new UsecodeScheduler(code, game.flags, world, map,
                (actor, session) -> fail("Unexpected gate dialogue"), line -> fail(line));
        PortcullisInteraction winches = new PortcullisInteraction(map);
        double time = 0;
        for (int[] coords : new int[][]{{1096, 2213, 1102, 2217}, {1013, 2104, 1017, 2097}, {1013, 2328, 1017, 2334}}) {
            int x = coords[0] + 1, y = coords[1];
            assertTrue(new ActorMotion(map, avatar).move(x, y, 0));
            ObjectEntry winch = map.chunkAt(coords[0] / 16, y / 16).objects.stream()
                    .filter(o -> PortcullisInteraction.isWinch(o.shapeIndex) && ActorMotion.x(o) == coords[0]
                            && ActorMotion.y(o) == y).findFirst().orElseThrow();
            ObjectEntry gate = map.chunkAt(coords[2] / 16, coords[3] / 16).objects.stream()
                    .filter(o -> (o.shapeIndex == 271 || o.shapeIndex == 272) && o.quality == winch.quality)
                    .findFirst().orElseThrow();
            for (int lift : new int[]{4, 0, 4}) {
                // The guards call 0x834 to schedule the original winch and gate animations.
                Usecode.Session session = code.start(0x834, avatar, Usecode.INTERNAL, game.flags, world);
                assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
                for (int tick = 0; tick < 16; tick++) {
                    time += .11;
                    scripts.update(time, 12);
                    winches.update(.11f, x, y, 0, 4);
                }
                assertEquals(gate.tz, lift);
                assertFalse(winches.moving());
            }
            assertEquals(winches.activate(winch, x, y, 0, 4), PortcullisInteraction.Result.LOWERING);
            for (int tick = 0; tick < 4; tick++) winches.update(.11f, x, y, 0, 4);
            assertEquals(gate.tz, 0);
        }
    }

    private void checkSavedUsecode(GameData game, UsecodeWorld world, NpcSimulation clock,
            UsecodeScheduler scheduler) throws Exception {
        Usecode code = new Usecode(game.staticDir.resolve("USECODE"));
        ObjectEntry avatar = world.actor(-356);
        Inventory inventory = world.inventoryFor(avatar);
        ObjectEntry ring = inventory.create(298, 0, 0);
        ObjectEntry other = inventory.create(298, 0, 0);
        assertTrue(inventory.transfer(ring, avatar));
        assertTrue(inventory.transfer(other, avatar));
        assertNull(inventory.ready(ring, Equipment.Slot.FINGER));
        assertTrue(scheduler.scheduled(ring));
        assertNull(inventory.ready(other, Equipment.Slot.FINGER));
        assertFalse(scheduler.scheduled(ring));
        assertTrue(scheduler.scheduled(other));
        assertNull(inventory.unready(other));
        assertFalse(scheduler.scheduled(other));

        List<int[]> views = new java.util.ArrayList<>();
        scheduler.viewArea = views::add;
        List<int[]> tiles = new java.util.ArrayList<>();
        scheduler.viewTile = tiles::add;
        var viewer = scheduler.interact(inventory.create(770, 0, 0));
        assertEquals(viewer.waiting(), Usecode.Wait.DONE, viewer.error());
        assertEquals(tiles.size(), 1);
        assertEquals(tiles.get(0), new int[]{2892, 1420, 0});
        assertEquals(views.size(), 1);
        assertEquals(views.get(0), new int[]{2892, 1420, 3});
        world.intrinsic(0x92, new Object[]{-1}, avatar);
        assertSame(world.cameraActor, world.actor(-1));
        world.intrinsic(0x92, new Object[]{-356}, avatar);
        assertNull(world.cameraActor);

        Chunk room = GameData.chunkAt(game.regions, 2600 / 16, 2603 / 16);
        ObjectEntry encounter = room.objects.stream().filter(o -> o.egg != null && o.egg.data2 == 0x608)
                .findFirst().orElseThrow();
        EggActivation.markHatched(encounter);
        var interrupted = code.start(0x608, encounter, Usecode.EGG_PROXIMITY, game.flags, world);
        assertEquals(interrupted.waiting(), Usecode.Wait.TEXT, interrupted.error());
        assertEquals(world.speechTrack, 13);
        interrupted.interrupted();
        assertEquals(encounter.egg.typeWord & EggActivation.HATCHED, 0);
        var retry = code.start(0x608, encounter, Usecode.EGG_PROXIMITY, game.flags, world);
        OriginalConversationTest.settle(retry);
        assertEquals(retry.waiting(), Usecode.Wait.DONE);
        assertTrue(retry.transcript().size() > 1);
        ObjectEntry exit = room.objects.stream().filter(o -> o.egg != null && o.egg.data2 == 0x6dc)
                .findFirst().orElseThrow();
        OriginalConversationTest.settle(code.start(0x6dc, exit, Usecode.EGG_PROXIMITY, game.flags, world));
        assertEquals(world.outcome, UsecodeWorld.Outcome.LEFT);
        world.outcome = null;
        var wand = scheduler.interact(inventory.create(771, 0, 0));
        assertTrue(wand.selectTarget(ItemInteraction.target(inventory.create(305, 0, 0))));
        assertEquals(world.outcome, UsecodeWorld.Outcome.SAVED, wand.error());
        world.outcome = null;

        game.flags[0x57] = 1;
        ObjectEntry fallen = world.actor(-1);
        world.setFlag(fallen, 6, true);
        assertTrue(scheduler.relocate(fallen, ActorMotion.x(avatar) + 1, ActorMotion.y(avatar), avatar.tz, false));
        world.applyCombatDamage(fallen, 1000);
        assertTrue(world.canResurrect(fallen));
        world.applyCombatDamage(avatar, 1000);
        assertTrue(world.recovering);
        for (int i = 0; i < 8 && world.recovering; i++) clock.act(.2f);
        assertFalse(world.recovering);
        assertFalse(world.isDead(avatar));
        assertEquals(ActorMotion.x(avatar), 836);
        assertEquals(ActorMotion.y(avatar), 1733);
        assertSame(ring.owner, avatar);
        assertFalse(world.isDead(fallen));
        assertTrue(CombatAI.distance(avatar, fallen) < 10);

        // Compare the same owned food script in Skara Brae and Paws.
        var pending = new Usecode.Session[1];
        var guardMap = new WorldCollision(game.regions, game.records);
        var guards = new UsecodeScheduler(code, game.flags, world, guardMap,
                (actor, session) -> pending[0] = session, message -> assertFalse(message.contains("failed"), message));
        var members = world.partyMembers();
        inventory.remove(members, inventory.count(members, 644, -1, -1), 644, -1, -1);
        world.setFlag(avatar, 1, false);
        var motion = new ActorMotion(guardMap, avatar);
        assertTrue(motion.move(330, 1627, 0));
        int before = world.actors().size();
        ObjectEntry meal = inventory.create(377, 0, 0);
        assertTrue(guards.place(meal, 331, 1627, 0));
        world.intrinsic(0x21, new Object[]{avatar, 9, -31}, avatar);
        world.feed(meal, avatar);
        assertNull(meal.currentChunk);
        world.intrinsic(0x7c, new Object[0], avatar);
        assertEquals(world.actors().size(), before, "Neither guard intrinsic should spawn a guard here");
        guards.update(0, 12);
        assertNull(pending[0], "No arrest in Skara Brae");

        // Paws supports arrests, but attack_avatar alone does not create reinforcements.
        assertTrue(motion.move(836, 1733, 0));
        before = world.actors().size();
        world.intrinsic(0x7c, new Object[0], avatar);
        assertEquals(world.actors().size(), before);
        world.intrinsic(0x21, new Object[]{avatar, 9, -31}, avatar);
        ObjectEntry food = inventory.create(377, 0, 0);
        assertTrue(guards.place(food, 837, 1733, 1));
        world.feed(food, avatar);
        guards.update(0, 12);
        assertNotNull(pending[0], "Eating owned food in Paws must summon a guard");
        OriginalConversationTest.settle(pending[0]);
        assertTrue(pending[0].choices().contains("Yes"), pending[0].choices().toString());
        pending[0].choose("Yes");
        OriginalConversationTest.settle(pending[0]);
        for (int i = 1; i <= 15; i++) guards.update(i * .15, 12);
        assertEquals(ActorMotion.x(avatar), 420);
        assertEquals(ActorMotion.y(avatar), 295);
    }

    private void checkNpcPoses(GameData game) {
        var world = new UsecodeWorld(game.regions, game.records);
        var rendering = new ObjectRendering(game.records);
        for (ObjectEntry actor : world.actors()) {
            Frame sprite = rendering.frameFor(actor, 0);
            assertTrue(sprite.hasVisiblePixels(), "Empty initial sprite for NPC " + actor.npc.id);
            if (actor.frame.hasVisiblePixels()) {
                assertSame(sprite, actor.frame);
                continue;
            }
            // Two drakes and a sheep start on empty poses in the original roster.
            int pixel = 0;
            while ((sprite.pixels.get(pixel) & 255) == Palette.TRANSPARENT_INDEX) pixel++;
            int x = (ActorMotion.x(actor) + 1) * 8 - 1 - actor.tz * 4 - sprite.xleft + pixel % sprite.width;
            int y = (ActorMotion.y(actor) + 1) * 8 - 1 - actor.tz * 4 - sprite.yabove + pixel / sprite.width;
            assertSame(rendering.pickObject(List.of(actor), x, y, 0), actor);
            assertEquals(actor.frameIndex, actor.npc.frame);
        }

        ObjectEntry kissme = world.actor(-151);
        assertEquals(kissme.shapeIndex, 382);
        assertEquals(kissme.npc.schedule, NpcSimulation.DANCE);
        ActorMotion motion = new ActorMotion(new WorldCollision(game.regions, game.records), kissme);
        int original = kissme.frameIndex;
        for (Direction direction : Direction.values()) {
            int facing = PlayerMovement.standingFrame(direction);
            motion.schedulePose(facing, 15);
            assertEquals(kissme.frameIndex, facing);
            assertTrue(kissme.frame.hasVisiblePixels());
        }
        motion.frame(original);
    }

    private void checkBookPurchase(GameData game, Skin skin, Stage stage, UsecodeWorld world,
            Inventory inventory, UsecodeScheduler scripts, ObjectEntry companion) throws Exception {
        // Call the two original merchant helpers with a fixed price and spell.
        byte[] archive = java.nio.file.Files.readAllBytes(game.staticDir.resolve("USECODE"));
        var party = world.partyMembers();
        ObjectEntry first = inventory.create(Spellbook.SHAPE, 0, 0);
        ObjectEntry second = inventory.create(Spellbook.SHAPE, 0, 0);
        assertTrue(inventory.transfer(first, inventory.holder));
        assertTrue(inventory.add(inventory.holder, 10, 644, 0, 0));
        int gold = inventory.count(party, 644, -1, -1);
        // Original general-goods routine 08F8 sells one ring for three coins.
        byte[] order = UsecodeTest.function(0x7ffd, 0, 1, "", new int[]{0x8f8},
                0x44, 0, 0x44, 0, 0x44, 0, 0x44, 3, 0x44, 1, 0x44, 0, 0x1f, 42, 1,
                0x24, 0, 0, 0x12, 0, 0, 0x25);
        int rings = inventory.count(party, 298, -1, -1);
        int strength = inventory.holder.npc.properties[0];
        inventory.holder.npc.properties[0] = 0;
        try {
            var orderSession = new Usecode(UsecodeTest.join(archive, order)).start(0x7ffd, companion, game.flags, world);
            OriginalConversationTest.settle(orderSession);
            assertSame(orderSession.speaker(), companion, "The merchant helper must restore the speaker");
        } finally {
            inventory.holder.npc.properties[0] = strength;
        }
        assertEquals(inventory.count(party, 298, -1, -1), rings + 1);
        assertEquals(inventory.count(party, 644, -1, -1), gold - 3);
        assertTrue(inventory.add(inventory.holder, 3, 644, 0, 0));
        var panel = new ConversationPanel(game.dayPalette(), skin, stage, game.staticDir, scripts, world);
        stage.addActor(panel);
        try {
            for (int pass = 0; pass < 3; pass++) {
                if (pass == 1) assertTrue(inventory.transfer(second, companion));
                byte[] caller = UsecodeTest.function(0x7ffe, 0, 1, "", new int[]{pass == 1 ? 0x924 : 0x923},
                        0x1f, 5, 0, 0x1f, 24, 0, 0x24, 0, 0, 0x12, 0, 0, 0x25);
                var sale = new Usecode(UsecodeTest.join(archive, caller)).start(0x7ffe, companion, game.flags, world);
                panel.present(companion, sale, true);
                assertEquals(sale.waiting(), Usecode.Wait.CHOICE, sale.error());
                panel.keyDown(com.badlogic.gdx.Input.Keys.NUM_1);
                if (pass > 0) {
                    assertEquals(sale.waiting(), Usecode.Wait.SPELLBOOK, sale.error());
                    assertEquals(sale.purchaseSpell(), 24);
                    assertEquals(inventory.count(party, 644, -1, -1), gold - 5);
                    var picker = stage.getRoot().<com.badlogic.gdx.scenes.scene2d.ui.Dialog>findActor("merchant-books");
                    picker.validate();
                    assertTrue(picker.<TextButton>findActor("merchant-book-0").isDisabled());
                    assertFalse(sale.selectSpellbook(0));
                    assertFalse(second.spellbook.knows(24));
                    if (pass == 1) panel.keyDown(com.badlogic.gdx.Input.Keys.ESCAPE);
                    else click(picker.findActor("merchant-book-1"));
                }
                assertEquals(sale.waiting(), Usecode.Wait.DONE, sale.error());
                assertFalse(panel.choosingBook());
                assertTrue(first.spellbook.knows(24));
                assertEquals(second.spellbook.knows(24), pass == 2);
                assertEquals(inventory.count(party, 644, -1, -1), gold - (pass == 2 ? 10 : 5));
            }
        } finally {
            panel.dispose();
            Inventory.detach(first);
            Inventory.detach(second);
        }
    }

    private void checkMagic(GameData game, Skin skin, Stage stage, UsecodeWorld world,
            Inventory inventory, UsecodeScheduler scripts, ObjectEntry companion) throws Exception {
        ObjectEntry avatar = inventory.holder;
        ObjectEntry book = inventory.create(Spellbook.SHAPE, 0, 0);
        assertTrue(inventory.transfer(book, avatar));
        SpellCasting magic = new SpellCasting(inventory, world, scripts, book);
        ObjectEntry other = inventory.create(Spellbook.SHAPE, 0, 0);
        assertTrue(inventory.transfer(other, companion));
        other.spellbook.learn(14);
        var books = SpellCasting.books(inventory, world.partyMembers());
        assertSame(books.get(0), book);
        assertSame(books.get(1), other);
        assertEquals(SpellCatalog.DESCRIPTIONS.length, SpellCatalog.NAMES.length);
        for (int id = 0; id < 72; id++) {
            assertFalse(SpellCatalog.DESCRIPTIONS[id].isBlank(), SpellCatalog.NAMES[id]);
            assertTrue(scripts.hasSpell(id));
            assertFalse(scripts.incantation(id).isEmpty());
            assertNotNull(magic.blocked(id, magic.counts(avatar)));
            assertTrue(book.spellbook.learn(id));
            assertFalse(book.spellbook.learn(id));
        }
        assertNotNull(magic.cast(18, companion));
        int mana = world.actorProperties(avatar)[5];
        assertTrue(inventory.add(avatar, 3, 842, 0, 4));
        assertTrue(inventory.add(avatar, 3, 842, 0, 5));
        assertTrue(inventory.add(companion, 4, 842, 0, 7));
        other.spellbook.bookmark = 3;
        var faces = new ConversationPanel(game.dayPalette(), skin, stage, game.staticDir, scripts, world);
        SpellbookDialog dialog = new SpellbookDialog(game, skin, inventory, world, scripts, books,
                id -> faces.portraitTexture(id, 0), () -> {});
        try {
            dialog.open(stage, 1);
            dialog.validate();
            assertNull(dialog.findActor("spell-bookmark"));
            assertTrue(dialog.<Label>findActor("spell-caster").getText().toString().startsWith(UsecodeWorld.name(companion)));
            assertNotNull(dialog.findActor("spell-caster-portrait"));
            com.badlogic.gdx.scenes.scene2d.ui.Label description = dialog.findActor("spell-description");
            assertEquals(description.getText().toString(), SpellCatalog.DESCRIPTIONS[14]);
            dialog.keyDown(com.badlogic.gdx.Input.Keys.NUM_1);
            com.badlogic.gdx.scenes.scene2d.ui.Label availability = dialog.findActor("spell-availability");
            assertEquals(availability.getText().toString(), "Not learned in this book");
            dialog.validate();
            com.badlogic.gdx.scenes.scene2d.ui.Table unknown = dialog.findActor("spell-8");
            com.badlogic.gdx.scenes.scene2d.ui.Table known = dialog.findActor("spell-14");
            assertNotEquals(unknown.getChildren().first().getColor(), com.badlogic.gdx.graphics.Color.WHITE);
            assertEquals(known.getChildren().first().getColor(), com.badlogic.gdx.graphics.Color.WHITE);
            assertSame(unknown.getBackground(), known.getBackground());
            var batch = mock(com.badlogic.gdx.graphics.g2d.Batch.class);
            when(batch.getColor()).thenReturn(com.badlogic.gdx.graphics.Color.WHITE.cpy());
            unknown.getChildren().first().draw(batch, 1f);
            verify(batch).setPackedColor(anyFloat());
            click(dialog.findActor("spell-tab-0"));
            assertTrue(dialog.<Label>findActor("spell-caster").getText().toString().startsWith("Avatar"));
            dialog.validate();
            click(dialog.findActor("circle-2"));
            dialog.keyDown(com.badlogic.gdx.Input.Keys.NUM_3);
            click(dialog.findActor("spell-combat"));
            assertEquals(book.spellbook.combatSpell(), SpellCatalog.FIRE_BLAST);
            assertNotNull(dialog.findActor("spell-auto-18"));
            assertEquals(other.spellbook.bookmark, 3);
            click(dialog.findActor("spell-combat"));
            assertEquals(book.spellbook.combatSpell(), -1);
            assertNull(dialog.findActor("spell-auto-18"));
            dialog.validate();
            click(dialog.findActor("circle-8"));
            dialog.validate();
            description = dialog.findActor("spell-description");
            assertEquals(description.getText().toString(), SpellCatalog.DESCRIPTIONS[64]);
            dialog.keyDown(com.badlogic.gdx.Input.Keys.NUM_8);
            dialog.validate();
            description = dialog.findActor("spell-description");
            assertEquals(description.getText().toString(), SpellCatalog.DESCRIPTIONS[71]);
            assertTrue(SpellCatalog.supported(71));
            assertTrue(description.getHeight() >= description.getPrefHeight());
            dialog.validate();
            assertTrue(dialog.getWidth() <= stage.getWidth());
            assertTrue(dialog.getHeight() <= stage.getHeight());
            click(dialog.findActor("circle-1"));
            dialog.validate();
            com.badlogic.gdx.scenes.scene2d.ui.Table spell = dialog.findActor("spell-9");
            spell.validate();
            assertEquals(spell.getChildren().size, 1);
            var glyph = (com.badlogic.gdx.scenes.scene2d.ui.Image) spell.getChildren().first();
            glyph.validate();
            assertEquals(glyph.getImageWidth(), 88f);
            assertEquals(glyph.getImageHeight(), 32f);
            assertSame(spell.hit(2, 2, true), spell);
            click(spell);
            dialog.validate();
            spell = dialog.findActor("spell-9");
            assertNotNull(spell.getBackground());
            availability = dialog.findActor("spell-availability");
            assertEquals(availability.getText().toString(), "Ready to cast");
            dialog.keyDown(com.badlogic.gdx.Input.Keys.PAGE_DOWN);
            dialog.keyDown(com.badlogic.gdx.Input.Keys.PAGE_UP);
            int[] beforeCancel = magic.counts(avatar);
            dialog.keyDown(com.badlogic.gdx.Input.Keys.ENTER);
            dialog.validate();
            var avatarTarget = dialog.findActor("spell-target-0");
            var companionTarget = dialog.findActor("spell-target-1");
            assertEquals(avatarTarget.getY(), companionTarget.getY());
            assertTrue(avatarTarget.getRight() < companionTarget.getX());
            assertSame(companionTarget.hit(30, 42, true), companionTarget, "Portrait selects the target");
            assertSame(companionTarget.hit(140, 42, true), companionTarget, "Health bar selects the target");
            dialog.keyDown(com.badlogic.gdx.Input.Keys.ESCAPE);
            assertEquals(world.actorProperties(avatar)[5], mana);
            assertEquals(magic.counts(avatar), beforeCancel);
            assertNull(dialog.findActor("spell-target-1"));
            click(dialog.findActor("spell-reagents"));
            dialog.validate();
            com.badlogic.gdx.scenes.scene2d.Actor first = dialog.findActor("spell-supplies-0");
            com.badlogic.gdx.scenes.scene2d.Actor second = dialog.findActor("spell-supplies-1");
            assertEquals(first.getY(), second.getY());
            assertTrue(first.getX() + first.getWidth() < second.getX());
            click(second);
            dialog.validate();
            click(dialog.findActor("spell-pool"));
            assertTrue(magic.counts(avatar)[7] >= 4);
            dialog.keyDown(com.badlogic.gdx.Input.Keys.ESCAPE);
            world.setFlag(companion, 8, true);
            int[] before = magic.counts(avatar);
            dialog.keyDown(com.badlogic.gdx.Input.Keys.ENTER);
            dialog.validate();
            assertEquals(dialog.<Label>findActor("spell-condition-1").getText().toString(), "Poisoned");
            click(dialog.findActor("spell-target-1"));
            assertNull(dialog.getStage());
            assertEquals(world.actorProperties(avatar)[5], mana - 1);
            assertEquals(magic.counts(avatar)[4], before[4] - 1);
            assertEquals(magic.counts(avatar)[5], before[5] - 1);
            for (int i = 1; i < 16; i++) scripts.update(i * .1, 12);
            assertEquals(world.objectFlags(companion) & 256, 0L);
            assertEquals(avatar.frameIndex & 15, 0);
        } finally {
            dialog.dismiss();
            faces.dispose();
            Inventory.detach(book);
            Inventory.detach(other);
        }
    }

    private void checkArrestPanel(ConversationPanel panel, GameData game, UsecodeWorld world) throws Exception {
        // Force the original guard script's bribe branch without spending party gold.
        ObjectEntry guard = world.actor(-258);
        var attacks = new java.util.ArrayList<Object>();
        var arrest = new Usecode(game.staticDir.resolve("USECODE")).start(Usecode.ARREST, guard, game.flags,
                (id, args, caller) -> {
                    if (id == 0x18) return List.of(836, 1733, 0);
                    if (id == 0x28) return 101;
                    if (id == 0x10) return 1;
                    if (id == 0x7c) {
                        attacks.add(caller);
                        return 0;
                    }
                    return world.intrinsic(id, args, caller);
                });
        panel.present(guard, arrest, true);
        TextButton close = panel.findActor("conversation-close");
        assertEquals(arrest.waiting(), Usecode.Wait.CHOICE, arrest.error());
        assertFalse(close.isVisible());
        panel.close();
        assertTrue(panel.keyDown(com.badlogic.gdx.Input.Keys.ESCAPE));
        assertTrue(panel.isOpen());
        panel.keyDown(com.badlogic.gdx.Input.Keys.NUM_1 + arrest.choices().indexOf("Yes"));
        for (int i = 0; i < 2; i++) {
            assertEquals(arrest.waiting(), Usecode.Wait.NUMBER, arrest.error());
            assertFalse(close.isVisible());
            panel.close();
            assertTrue(panel.keyDown(com.badlogic.gdx.Input.Keys.ESCAPE));
            assertTrue(panel.isOpen());
            panel.<com.badlogic.gdx.scenes.scene2d.ui.TextField>findActor("conversation-number").setText("0");
            panel.keyDown(com.badlogic.gdx.Input.Keys.ENTER);
        }
        assertEquals(attacks.size(), 1);
        assertFalse(panel.isOpen());
    }

    private void checkPartyInventory(GameData game) throws Exception {
        com.badlogic.gdx.Input input = Gdx.input;
        com.badlogic.gdx.Files files = Gdx.files;
        com.badlogic.gdx.Application app = Gdx.app;
        try {
            Gdx.input = mock(com.badlogic.gdx.Input.class);
            Gdx.files = new HeadlessFiles();
            Gdx.app = mock(com.badlogic.gdx.Application.class);
            Skin skin = new FreeTypeSkin(Gdx.files.classpath("skin/uiskin.json"));
            Stage stage = new Stage(new ScreenViewport(), mock(Batch.class));
            try {
                stage.getViewport().update(1456, 912, true);
                UsecodeWorld world = new UsecodeWorld(game.regions, game.records);
                ObjectEntry companion = world.actor(-1);
                assertNotNull(companion);
                UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")),
                        game.flags, world, new WorldCollision(game.regions, game.records),
                        (actor, session) -> fail("Unexpected modal session"), line -> fail(line));
                ConversationPanel panel = new ConversationPanel(game.dayPalette(), skin, stage, game.staticDir, scripts, world);
                try {
                    stage.addActor(panel);
                    panel.fit(GameFrame.panelBounds(1456, 912, 32, 80, Ultima7.MAP_VIEWPORT_DIM));
                    panel.act(0);
                    PartyOverview overview = panel.findActor("party-overview");
                    assertEquals(overview.getChildren().size, world.partyMembers().size());
                    Label condition = overview.findActor("party-condition-0");
                    ObjectEntry leader = world.actor(-356);
                    world.setFlag(leader, StatusEffects.POISON, true);
                    panel.act(.25f);
                    assertEquals(condition.getText().toString(), "Poisoned");
                    world.setFlag(leader, StatusEffects.POISON, false);
                    world.setFlag(leader, 1, true);
                    panel.act(.25f);
                    assertEquals(condition.getText().toString(), "Asleep");
                    world.setFlag(leader, 1, false);
                    panel.act(.25f);
                    assertEquals(condition.getText().toString(), "");
                    var sheet = new StatsDialog(skin, world, id -> panel.portraitTexture(id, 0), () -> {});
                    sheet.show(stage, null);
                    sheet.fit(stage);
                    assertNotNull(sheet.<com.badlogic.gdx.scenes.scene2d.ui.Image>findActor("stats-portrait-0").getDrawable());
                    assertNotNull(panel.portraitTexture(1, 0));
                    sheet.hide(null);
                    scripts.say(companion, "First");
                    ObjectEntry petre = world.actors().stream().filter(a -> "Petre".equals(UsecodeWorld.name(a)))
                            .findFirst().orElseThrow();
                    scripts.say(petre, "Second");
                    assertFalse(panel.isOpen());
                    com.badlogic.gdx.scenes.scene2d.ui.ScrollPane pane = panel.findActor("conversation-transcript");
                    com.badlogic.gdx.scenes.scene2d.Group rows = (com.badlogic.gdx.scenes.scene2d.Group) pane.getActor();
                    assertEquals(((Label) rows.getChildren().get(0)).getText().toString(), "Iolo: First");
                    assertEquals(((Label) rows.getChildren().get(1)).getText().toString(), "Petre: Second");

                    ObjectEntry timeLord = new ObjectEntry();
                    timeLord.shapeIndex = 617;
                    Usecode.Session audience = new Usecode(game.staticDir.resolve("USECODE"))
                            .start(timeLord.shapeIndex, timeLord, new byte[game.flags.length], world);
                    panel.present(timeLord, audience, false);
                    assertEquals(panel.<Label>findActor("conversation-speaker").getText().toString(), "The Time Lord");
                    audience.choose("about time");
                    OriginalConversationTest.settle(audience);
                    assertTrue(audience.choices().contains("Wisps"));
                    audience.choose("Wisps");
                    panel.present(timeLord, audience, false);
                    assertEquals(((Label) rows.getChildren().get(rows.getChildren().size - 2)).getText().toString(), "The Time Lord");
                    panel.close();

                    checkArrestPanel(panel, game, world);
                    byte[] menu = UsecodeTest.function(0x900, 0, 1, "job\0Hello\0Welcome\0", new int[0],
                            0x1c,4,0, 0x33, 0x1c,10,0, 0x33,
                            0x1d,0,0, 0x39,5,0,1, 0x38,10,0,0, 0x12,0,0, 0x2f,0,0, 0x33, 0x25);
                    Usecode.Session session = new Usecode(menu).start(0x900, companion, game.flags, world);
                    panel.present(companion, session, true);
                    assertNull(overview.getStage(), "Dialogue should have the whole panel");
                    assertEquals(session.waiting(), Usecode.Wait.CHOICE);
                    assertTrue(panel.findActor("conversation-close").isVisible());
                    assertNotNull(panel.findActor("conversation-choice-job"));
                    assertEquals(((Label) rows.getChildren().first()).getText().toString(), "Hello");
                    assertEquals(((Label) rows.getChildren().peek()).getText().toString(), "Welcome");
                    assertTrue(panel.keyDown(com.badlogic.gdx.Input.Keys.NUM_1));
                    assertNull(panel.findActor("conversation-continue"));
                    Label reply = (Label) rows.getChildren().get(2);
                    assertEquals(reply.getText().toString(), "> job");
                    assertSame(reply.getStyle().font, skin.getFont("bold24"));
                    assertSame(((Label) rows.getChildren().peek()).getStyle().font, skin.getFont("font24"));
                    assertEquals(((Label) rows.getChildren().peek()).getText().toString(), "job");
                    assertEquals(session.waiting(), Usecode.Wait.DONE);
                    assertFalse(panel.isOpen());
                    assertSame(overview.getStage(), stage);

                    Inventory carried = new Inventory(game.records, world.actor(-356));
                    for (int shape : new int[]{627, 340, 641}) {
                        ObjectEntry tool = carried.create(shape, 1, 0);
                        tool.owner = carried.holder;
                        carried.holder.contents.add(tool);
                        try {
                            assertEquals(ItemInteraction.action(carried, tool, false, false), ItemInteraction.Action.SCRIPT);
                            assertTrue(scripts.hasItemScript(tool));
                            Usecode.Session use = scripts.interact(tool);
                            panel.present(tool, use, true);
                            assertTrue(panel.targeting(), "Shape " + shape + " " + use.waiting() + " " + use.error());
                            assertSame(panel.targetSource(), tool);
                            panel.close();
                            assertEquals(use.waiting(), Usecode.Wait.DONE, "Shape " + shape + " " + use.error());
                            assertFalse(panel.isOpen());
                            if (shape == 340) {
                                // The original invalid-target branch can consume the potion on a die roll.
                                Inventory.detach(tool);
                                tool = carried.create(shape, 1, 0);
                                tool.owner = carried.holder;
                                carried.holder.contents.add(tool);
                                Usecode.Session drink = scripts.interact(tool);
                                panel.present(tool, drink, true);
                                panel.selectTarget(ItemInteraction.target(carried.holder));
                                assertEquals(drink.waiting(), Usecode.Wait.DONE, drink.error());
                                assertNull(tool.owner);
                                assertFalse(carried.holder.contents.contains(tool));
                                assertTrue(world.asleep(carried.holder));
                                world.sleeping(carried.holder, false);
                            }
                        } finally {
                            Inventory.detach(tool);
                        }
                    }
                } finally {
                    panel.dispose();
                }
                world.intrinsic(0x1e, new Object[]{companion}, companion);
                List<ObjectEntry> drinks = new java.util.ArrayList<>();
                Inventory inventory = new Inventory(game.records, world.actor(-356));
                GameScreen.PartyChoiceDialog fountain = new GameScreen.PartyChoiceDialog(skin, world,
                        inventory.create(893, 0, 0), drinks::add);
                fountain.show(stage, null);
                fountain.centerOn(stage);
                fountain.validate();
                assertNull(fountain.findActor("fountain-member-" + world.actors().stream()
                        .filter(a -> "Petre".equals(UsecodeWorld.name(a))).findFirst().orElseThrow().npc.id));
                click(fountain.findActor("fountain-member-0"));
                click(fountain.findActor("fountain-member-1"));
                click(fountain.findActor("fountain-cancel"));
                assertEquals(drinks.size(), 3);
                assertSame(drinks.get(0), world.actor(-356));
                assertSame(drinks.get(1), companion);
                assertNull(drinks.get(2));
                fountain.hide(null);
                ObjectEntry bread = inventory.create(377, 0, 0);
                assertTrue(inventory.transfer(bread, inventory.holder));
                int originalFood = world.actorProperties(companion)[9];
                world.intrinsic(0x21, new Object[]{companion, 9, 6 - originalFood}, companion);
                GameScreen.PartyChoiceDialog eat = new GameScreen.PartyChoiceDialog(skin, world, bread,
                        member -> world.feed(bread, member));
                eat.show(stage, null);
                eat.validate();
                TextButton iolo = eat.findActor("food-member-1");
                assertTrue(iolo.getText().toString().contains("Hungry"));
                click(iolo);
                assertEquals(world.actorProperties(companion)[9], 10);
                assertNull(bread.owner);
                assertFalse(inventory.holder.contents.stream().anyMatch(o -> o == bread));
                eat.hide(null);
                world.intrinsic(0x21, new Object[]{companion, 9, 31}, companion);
                assertEquals(world.actorProperties(companion)[9], 31);
                assertTrue(inventory.transfer(bread, inventory.holder));
                world.feed(bread, companion);
                assertSame(bread.owner, inventory.holder);
                // Feed Iolo from the Avatar's bag, including the last few points above
                // the ordinary single-meal refusal threshold. Leave the spare portion.
                int avatarFood = world.actorProperties(inventory.holder)[9];
                ObjectEntry bag = inventory.create(801, 0, 0);
                bag.owner = inventory.holder;
                inventory.holder.contents.add(0, bag);
                Inventory.detach(bread);
                ObjectEntry rolls = inventory.create(377, 0, 2);
                ObjectEntry spare = inventory.create(377, 0, 0);
                for (ObjectEntry portion : List.of(bread, rolls, spare)) {
                    portion.owner = bag;
                    bag.contents.add(portion);
                }
                world.intrinsic(0x21, new Object[]{companion, 9, -6}, companion);
                StatsDialog stats = new StatsDialog(skin, world, id -> null, () -> fail("Unexpected stats close"));
                stats.show(stage, null);
                stats.fit(stage);
                click(stats.findActor("stats-eat-1"));
                assertEquals(world.actorProperties(companion)[9], 31);
                assertEquals(world.actorProperties(inventory.holder)[9], avatarFood);
                assertEquals(bag.contents, List.of(spare));
                assertTrue(stats.<TextButton>findActor("stats-eat-1").isDisabled());
                assertEquals(stats.<Label>findActor("stats-Food-1").getText().toString(), "31 / 31");
                assertTrue(stats.<Label>findActor("stats-food-stock").getText().toString().endsWith("2 eaten"));
                stats.hide(null);
                // Isolate the spare bread from the original party supplies.
                var carried = new java.util.IdentityHashMap<ObjectEntry, List<ObjectEntry>>();
                for (ObjectEntry owner : world.partyMembers()) {
                    carried.put(owner, List.copyOf(owner.contents));
                    owner.contents.clear();
                }
                inventory.holder.contents.add(bag);
                world.intrinsic(0x21, new Object[]{companion, 9, -31}, companion);
                stats = new StatsDialog(skin, world, id -> null, () -> fail("Unexpected stats close"));
                stats.show(stage, null);
                stats.fit(stage);
                click(stats.findActor("stats-eat-1"));
                assertTrue(bag.contents.isEmpty());
                assertEquals(world.actorProperties(companion)[9], 4);
                assertEquals(stats.<Label>findActor("stats-Food-1").getText().toString(), "4 / 31");
                assertEquals(stats.<Label>findActor("stats-food-stock").getText().toString(), "0 left · 1 eaten");
                assertTrue(stats.<TextButton>findActor("stats-eat-0").isDisabled());
                assertTrue(stats.<TextButton>findActor("stats-eat-1").isDisabled());
                assertEquals(world.eatToFull(companion), 0);
                assertEquals(world.actorProperties(companion)[9], 4);
                stats.hide(null);
                inventory.holder.contents.clear();
                carried.forEach((owner, items) -> owner.contents.addAll(items));
                Inventory.detach(bag);
                world.intrinsic(0x21, new Object[]{companion, 9, originalFood - 4}, companion);
                assertTrue(inventory.add(companion, 5, 644, 0, 0));
                for (int shape : new int[]{802, 800}) {
                    ObjectEntry container = inventory.create(shape, 0, 0);
                    ObjectEntry map = inventory.create(178, 0, 0);
                    map.owner = container;
                    container.contents.add(map);
                    InventoryDialog.WorldActions actions = mock(InventoryDialog.WorldActions.class);
                    InventoryDialog loot = new InventoryDialog(game, skin, world.partyMembers(),
                            new ItemNames(game.staticDir.resolve("TEXT.FLX"), game.records), actions, () -> {}, container);
                    try {
                        loot.open(stage);
                        click(loot.findActor("inventory-member-1"));
                        loot.validate();
                        com.badlogic.gdx.scenes.scene2d.ui.ScrollPane upper = loot.findActor("inventory-container-items");
                        Actor row = upper.findActor("inventory-item-178-0");
                        when(actions.targeting()).thenReturn(true);
                        click(row);
                        verify(actions).target(map);
                        when(actions.targeting()).thenReturn(false);
                        click(row);
                        assertSame(map.owner, container);
                        click(row);
                        assertSame(map.owner, companion);
                        assertEquals(map.inventorySlot, -1);
                        assertTrue(container.contents.isEmpty());
                        assertNull(upper.findActor("inventory-item-178-0"));
                        verify(actions, never()).activate(any(), same(map), any());
                        assertTrue(loot.shortcut(com.badlogic.gdx.Input.Keys.U));
                        verify(actions).activate(any(), same(map), eq(ItemInteraction.Action.MAP));
                        Inventory.detach(map);
                        map.owner = container;
                        container.contents.add(map);
                        click(loot.findActor("inventory-take-all"));
                        assertSame(map.owner, companion);
                        Inventory.detach(map);
                        map.owner = container;
                        container.contents.add(map);
                        click(loot.findActor("inventory-distribute"));
                        assertTrue(container.contents.isEmpty());
                        assertTrue(map.owner == companion || map.owner == inventory.holder);
                    } finally {
                        loot.dismiss();
                        Inventory.detach(map);
                    }
                }
                int total = inventory.count(world.partyMembers(), 644, -1, -1);
                InventoryDialog view = new InventoryDialog(game, skin, world.partyMembers(),
                        new ItemNames(game.staticDir.resolve("TEXT.FLX"), game.records),
                        mock(InventoryDialog.WorldActions.class), () -> {}, null);
                try {
                    view.open(stage);
                    assertFalse(view.getTitleTable().isVisible());
                    assertNotNull(view.findActor("inventory-member-0"));
                    assertNotNull(view.findActor("inventory-member-1"));
                    assertNotNull(game.records.get(801).frame(0).texture);
                    assertNotNull(game.records.get(178).frame(0).texture);
                    for (int width : new int[]{1456, 1024}) {
                        stage.getViewport().update(width, 768, true);
                        view.centerOn(stage);
                        assertEquals(view.getWidth(), (float) width);
                        assertEquals(view.getHeight(), 768f);
                        TextButton combine = view.findActor("inventory-combine-items");
                        TextButton drop = view.findActor("inventory-drop");
                        assertSame(drop.getParent(), combine.getParent());
                        assertEquals(drop.getY(), combine.getY());
                        assertTrue(drop.getRight() < combine.getX());
                        assertTrue(combine.getWidth() > 0);
                        assertTrue(view.findActor("inventory-items").getWidth() > 200);
                        Actor firstSlot = view.findActor("inventory-slot-0");
                        Actor lastSlot = view.findActor("inventory-slot-17");
                        assertTrue(firstSlot.getWidth() > 60);
                        assertTrue(lastSlot.getHeight() >= 50);
                        assertTrue(view.findActor("inventory-inspection").getHeight() > 40);
                        click(view.findActor("inventory-sort"));
                        click(view.findActor("inventory-filter-Food"));
                        click(view.findActor("inventory-filter-All"));
                    }
                    Label title = view.findActor("inventory-member-title");
                    Image artwork = view.findActor("inventory-artwork");
                    TextureRegion avatarArt = ((TextureRegionDrawable) artwork.getDrawable()).getRegion();
                    click(view.findActor("inventory-member-1"));
                    assertNotSame(((TextureRegionDrawable) artwork.getDrawable()).getRegion().getTexture(), avatarArt.getTexture());
                    assertEquals(title.getText().toString(), UsecodeWorld.name(companion));
                    assertTrue(view.shortcut(com.badlogic.gdx.Input.Keys.NUM_1));
                    ObjectEntry satchel = inventory.create(801, 0, 0);
                    ObjectEntry watch = inventory.create(159, 0, 0);
                    satchel.owner = companion;
                    companion.contents.add(satchel);
                    watch.owner = satchel;
                    satchel.contents.add(watch);
                    try {
                        click(view.findActor("inventory-party"));
                        com.badlogic.gdx.scenes.scene2d.ui.TextField field = view.findActor("inventory-search");
                        field.setText("pocketwatch");
                        Actor match = view.findActor("inventory-item-159-0");
                        assertNotNull(match);
                        assertTrue(match.getWidth() >= 60);
                        click(match);
                        assertSame(watch.owner, satchel);
                        assertTrue(view.shortcut(com.badlogic.gdx.Input.Keys.NUM_2));
                        assertNotNull(view.findActor("inventory-item-159-0"));
                        field.setText("");
                    } finally {
                        Inventory.detach(satchel);
                    }
                    int before = inventory.gold(companion);
                    click(view.findActor("inventory-combine-items"));
                    assertEquals(inventory.gold(companion), before);
                    click(view.findActor("inventory-pool-gold"));
                    assertEquals(title.getText().toString(), UsecodeWorld.name(companion));
                    assertEquals(inventory.gold(companion), total);
                    assertEquals(inventory.gold(inventory.holder), 0);
                } finally {
                    view.dismiss();
                }
                checkEncounterOverlay(game, skin, stage);
                checkBookPurchase(game, skin, stage, world, inventory, scripts, companion);
                checkMagic(game, skin, stage, world, inventory, scripts, companion);
            } finally {
                stage.dispose();
                skin.dispose();
            }
        } finally {
            Gdx.input = input;
            Gdx.files = files;
            Gdx.app = app;
        }
    }

    @Test
    public void dimensionsComeFromEachShapesOwnTriplet() {
        byte[] tfa = {0, 0, 0, (byte) (5 << 5), (byte) 0x80, (byte) (0x80 | (3 << 3) | 6)};
        ShapeRecord first = record(0, new byte[0]);
        ShapeRecord second = record(1, new byte[0]);
        first.setShapeInfo(tfa);
        second.setShapeInfo(tfa);
        assertEquals(first.dims, new int[]{1, 1, 0});
        assertEquals(second.dims, new int[]{7, 4, 5});
        assertTrue(second.isNotSelectable());
        assertTrue(second.isTranslucent());
        assertEquals(second.get3dXtiles(32), 4);
        assertEquals(second.get3dYtiles(32), 7);
        ShapeRecord extra = record(1024, new byte[0]);
        extra.setShapeInfo(tfa);
        assertEquals(extra.dims, new int[]{1, 1, 0});
    }

    @Test
    public void sparseFlexArchivesKeepTheirIndices() {
        ByteBuffer archive = littleEndian(157);
        archive.putInt(0x54, 3);
        archive.putInt(0x80, 152);
        archive.putInt(0x84, 2);
        archive.putInt(0x90, 154);
        archive.putInt(0x94, 3);
        archive.position(152);
        archive.put(new byte[]{1, 2, 3, 4, 5});
        List<byte[]> entries = GameDataLoader.readFlex(archive);
        assertEquals(entries.size(), 3);
        assertEquals(entries.get(0), new byte[]{1, 2});
        assertNull(entries.get(1));
        assertEquals(entries.get(2), new byte[]{3, 4, 5});
    }

    @Test
    public void omittedPixelsStayTransparentAndBlackPixelsStayOpaque() {
        // A 4x3 frame: raw pixels on row 0; a literal plus a repeated run on row 1.
        ByteBuffer shape = littleEndian(37);
        shape.putInt(37).putInt(8);
        shape.putShort((short) 2).putShort((short) 1).putShort((short) 1).putShort((short) 1);
        shape.putShort((short) 4).putShort((short) -1).putShort((short) -1).put((byte) 0).put((byte) 7);
        shape.putShort((short) 7).putShort((short) 0).putShort((short) 0);
        shape.put((byte) 2).put((byte) 8).put((byte) 5).put((byte) 9);
        shape.putShort((short) 0);
        ShapeRecord record = record(150, shape.array());
        record.decodeFrames();
        try {
            Frame frame = record.frames[0];
            assertEquals(frame.pixels.array(), new byte[]{0, 7, -1, -1, -1, 8, 9, 9, -1, -1, -1, -1});
            Palette palette = new Palette(0, new byte[768]);
            assertEquals(palette.rgb(0), 0x000000ff);
            assertEquals(palette.rgb(255), 0);
        } finally {
            dispose(record);
        }
    }

    @Test
    public void spanLengthsAreUnsigned() {
        int width = 17000;
        ByteBuffer shape = littleEndian(24 + width);
        shape.putInt(shape.capacity()).putInt(8);
        shape.putShort((short) (width - 1)).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        shape.putShort((short) (width << 1)).putShort((short) 0).putShort((short) 0);
        for (int i = 0; i < width; i++) {
            shape.put((byte) 42);
        }
        shape.putShort((short) 0);
        ShapeRecord record = record(150, shape.array());
        record.decodeFrames();
        try {
            assertEquals(record.frames[0].pixels.get(width - 1), (byte) 42);
        } finally {
            dispose(record);
        }
    }

    @Test
    public void emptyRecordsHaveNoFrames() {
        ShapeRecord record = record(1024, new byte[0]);
        record.decodeFrames();
        assertEquals(record.frames.length, 0);
    }

    @Test
    public void iregRecordsConsumeAllBytesAndIncludeTheLastEntry() {
        GameData game = new GameData();
        ShapeRecord record = record(0, new byte[64]);
        record.frames = new Frame[]{new Frame(0, 8, 8)};
        try {
            game.records.add(record);
            Region region = new Region(0);
            region.chunks[0][0] = new Chunk(0, 0, 0, 0, 0, null);
            ByteBuffer entries = ByteBuffer.wrap(new byte[]{
                12, 1, 2, 0, 0, 0, 0, 0, 99, 0, 0x30, 0, 6,
                6, 3, 4, 0, 0, 0x50, 7
            }).order(ByteOrder.LITTLE_ENDIAN);
            GameDataLoader.readIRegObjects(game.records, region, entries);
            List<ObjectEntry> objects = region.chunks[0][0].objects;
            assertEquals(objects.size(), 2);
            assertEquals(objects.get(0).tx, 1);
            assertEquals(objects.get(0).ty, 2);
            assertEquals(objects.get(0).tz, 3);
            assertEquals(objects.get(1).tx, 3);
            assertEquals(objects.get(1).ty, 4);
            assertEquals(objects.get(1).tz, 5);
            assertEquals(objects.get(0).quality, 99);
            assertNull(objects.get(0).egg, "Twelve-byte non-egg entries must not become triggers");
            assertEquals(objects.get(1).quality, 7);
            record.tfa[1] = ShapeClass.HATCHABLE.id;
            region.chunks[0][0].objects.clear();
            GameDataLoader.readIRegObjects(game.records, region, ByteBuffer.wrap(new byte[]{
                12, 1, 2, 0, 0, 0x45, (byte) 0x80, 100, 7, 0x12, 0x20, (byte) 0xdb, 6
            }).order(ByteOrder.LITTLE_ENDIAN));
            ObjectEntry egg = region.chunks[0][0].objects.get(0);
            assertEquals(egg.egg.typeWord, 0x8045);
            assertEquals(egg.egg.type(), 5);
            assertEquals(egg.egg.criteria(), 4);
            assertEquals(egg.egg.probability, 100);
            assertEquals(egg.egg.data1, 0x1207);
            assertEquals(egg.egg.data2, 0x6db);
            assertEquals(egg.quality, 7);
            assertEquals(egg.tz, 2);
        } finally {
            dispose(record);
        }
    }

    @Test public void mapContainerContentsRemainInsideTheirContainer() {
        GameData game = new GameData();
        ShapeRecord bag = record(0, new byte[64]);
        bag.frames = new Frame[]{new Frame(0, 8, 8)};
        bag.tfa[1] = ShapeClass.CONTAINER.id;
        try {
            game.records.add(bag);
            Region region = new Region(0);
            region.chunks[0][0] = new Chunk(0,0,0,0,0,null);
            ByteBuffer data = ByteBuffer.wrap(new byte[]{
                12,1,2,0,0,1,0,0,0,0,0,0,0, // Nonempty bag on map.
                6,9,8,0,0,0,7, // Contained item, with container coordinates.
                1, // End bag.
                6,3,4,0,0,0,9 // Following map object.
            }).order(ByteOrder.LITTLE_ENDIAN);
            GameDataLoader.readIRegObjects(game.records, region,data);
            assertEquals(region.chunks[0][0].objects.size(),2);
            ObjectEntry container = region.chunks[0][0].objects.get(0);
            assertEquals(container.contents.size(),1);
            assertSame(container.contents.get(0).owner,container);
            assertNull(container.contents.get(0).currentChunk);
            assertEquals(container.contents.get(0).quality,7);
            assertEquals(region.chunks[0][0].objects.get(1).quality,9);
        } finally { dispose(bag); }
    }

    @Test
    public void rawTilesDoNotHaveShapeHeaders() {
        byte[] tiles = new byte[128];
        tiles[0] = 12;
        tiles[127] = 34;
        ShapeRecord record = record(0, tiles);
        record.decodeFrames();
        try {
            assertEquals(record.frames.length, 2);
            assertEquals(record.frames[0].pixels.get(0), (byte) 12);
            assertEquals(record.frames[1].pixels.get(63), (byte) 34);
        } finally {
            dispose(record);
        }
    }

    @Test
    public void neighborsCrossRegionBoundariesInTheCorrectDirection() {
        GameData game = new GameData();
        for (int sy = 0; sy < 12; sy++) {
            for (int sx = 0; sx < 12; sx++) {
                Region region = new Region(sy * 12 + sx);
                game.regions[sy][sx] = region;
                for (int cy = 0; cy < 16; cy++) {
                    for (int cx = 0; cx < 16; cx++) {
                        region.chunks[cy][cx] = new Chunk(sx, sy, cx, cy, 0, null);
                    }
                }
            }
        }
        int[][] directions = {{0, 0}, {0, -1}, {-1, -1}, {1, -1}, {-1, 0}, {1, 0}, {0, 1}, {1, 1}, {-1, 1}};
        for (int y : new int[]{0, 1, 15, 16, 31, 191}) {
            for (int x : new int[]{0, 1, 15, 16, 31, 191}) {
                Chunk chunk = game.regions[y / 16][x / 16].chunks[y % 16][x % 16];
                for (Chunk.Neighbor neighbor : Chunk.Neighbor.values()) {
                    int nx = x + directions[neighbor.ordinal()][0];
                    int ny = y + directions[neighbor.ordinal()][1];
                    Chunk expected = nx < 0 || ny < 0 || nx >= 192 || ny >= 192 ? null
                            : game.regions[ny / 16][nx / 16].chunks[ny % 16][nx % 16];
                    assertSame(game.neighbor(chunk, neighbor), expected, x + "," + y + " " + neighbor);
                }
            }
        }
    }

    @DataProvider
    public Object[][] tombstonePositions() {
        // Expected world pixel bounds from Exult's hotspot and the original shape 715/frame 0 extents.
        return new Object[][]{{1f, 0, 1925f, 22650f}, {2f, 0, 3850f, 45300f}, {2f, 3, 3826f, 45324f}};
    }

    @Test(dataProvider = "tombstonePositions")
    public void rendererUsesSignedFrameOffsets(float scale, int lift, float expectedX, float expectedY) {
        GameData game = new GameData();
        com.badlogic.gdx.Graphics savedGraphics = Gdx.graphics;
        ShapeRecord floor = record(0, new byte[64]);
        floor.frames = new Frame[]{new Frame(0, 8, 8)};
        floor.frames[0].texture = mock(TextureRegion.class);
        ShapeRecord tombstone = record(715, new byte[16]);
        tombstone.frames = new Frame[]{new Frame(0, -1, 18, 10, -2)};
        tombstone.frames[0].texture = mock(TextureRegion.class);
        tombstone.tfa[1] = 0x80; // Non-selectable does not mean invisible.
        try {
            for (int i = 0; i <= 715; i++) {
                game.records.add(i == 715 ? tombstone : floor);
            }
            Region[][] regions = game.regions;
            Region region = new Region(0);
            regions[0][0] = region;
            Shape[][] tiles = new Shape[16][16];
            for (Shape[] row : tiles) {
                java.util.Arrays.fill(row, new Shape(0, 0));
            }
            for (int cy = 0; cy < 16; cy++) {
                for (int cx = 0; cx < 16; cx++) {
                    region.chunks[cy][cx] = new Chunk(0, 0, cx, cy, 0, tiles);
                }
            }
            Chunk chunk = new Chunk(0, 0, 15, 15, 0, tiles);
            region.chunks[15][15] = chunk;
            ObjectEntry object = new ObjectEntry();
            object.shapeIndex = 715;
            object.tx = 2;
            object.ty = 0;
            object.tz = lift;
            object.currentChunk = chunk;
            chunk.objects.add(object);
            Batch batch = mock(Batch.class);
            Gdx.graphics = new MockGraphics();
            U7MapRenderer renderer = new U7MapRenderer(game, scale, batch);
            renderer.setView(new Matrix4(), expectedX - 2 * scale, expectedY - 2 * scale, 24 * scale, 16 * scale);
            renderer.render();
            verify(batch).draw(tombstone.frames[0].texture, expectedX, expectedY, 18 * scale, 9 * scale);
        } finally {
            Gdx.graphics = savedGraphics;
            dispose(floor);
            dispose(tombstone);
        }
    }

    private static ByteBuffer littleEndian(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Test
    public void rendererAppliesObserverCutawayAndDungeonMaskToDrawingAndPicking() throws Exception {
        GameData game = new GameData();
        com.badlogic.gdx.Graphics savedGraphics = Gdx.graphics;
        com.badlogic.gdx.graphics.GL20 savedGl = Gdx.gl;
        com.badlogic.gdx.graphics.GL20 savedGl20 = Gdx.gl20;
        CollisionTestWorld world = new CollisionTestWorld();
        world.chunk(0, 0);
        ShapeRecord floor = world.records.get(0);
        floor.frames = new Frame[]{new Frame(0, 8, 8)};
        floor.frames[0].texture = mock(TextureRegion.class);
        ShapeRecord cap = world.shape(180, true, false, 2, 2, 1);
        cap.tfa[1] = ShapeClass.BUILDING.id;
        ShapeRecord item = world.shape(1, false, false, 1, 1, 1);
        ShapeRecord roof = world.shape(156, false, false, 1, 1, 1);
        ShapeRecord mountain = world.shape(195, false, false, 1, 1, 1);
        for (ShapeRecord record : new ShapeRecord[]{cap, item, roof, mountain}) {
            record.frames = new Frame[]{new Frame(0, 16, 0, 0, 16)};
            record.frames[0].pixels.put(0, (byte) 7);
            record.frames[0].texture = mock(TextureRegion.class);
        }
        world.object(180, 8, 8, 5);
        world.object(156, 9, 9, 5);
        world.object(195, 6, 8, 0);
        ObjectEntry visible = world.object(1, 5, 5, 0);
        world.object(1, 9, 7, 0);
        U7MapRenderer renderer = null;
        try {
            game.records.addAll(world.records);
            System.arraycopy(world.regions, 0, game.regions, 0, world.regions.length);
            Gdx.graphics = new MockGraphics();
            Gdx.gl = mock(com.badlogic.gdx.graphics.GL20.class);
            Gdx.gl20 = Gdx.gl;
            Batch batch = mock(Batch.class);
            renderer = new U7MapRenderer(game, 2, batch);
            renderer.setView(new Matrix4(), 48, (GameData.MAP_TILE_HEIGHT * 8 - 88) * 2, 128, 128);
            renderer.setObserver(7, 7, 0);
            renderer.render();
            verify(batch, never()).draw(eq(cap.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            verify(batch).draw(any(com.badlogic.gdx.graphics.Texture.class), eq(40f),
                    eq((GameData.MAP_TILE_HEIGHT * 8 - 44) * 2f), eq(32f), eq(16f));
            assertSame(renderer.pickObject(47, 47), visible);
            byte[] colors = new byte[768];
            colors[7 * 3] = 63;
            game.palettes.add(new Palette(0, colors));
            byte[] png = SaveGameDialog.screenshot(renderer);
            com.badlogic.gdx.graphics.Pixmap preview = new com.badlogic.gdx.graphics.Pixmap(png, 0, png.length);
            try {
                assertEquals(preview.getWidth(), 64);
                assertEquals(preview.getHeight(), 64);
                assertEquals(preview.getPixel(47 - 24, 47 - 24), 0xfc0000ff);
                assertEquals(preview.getPixel(79 - 24, 63 - 24), 0x000000ff);
            } finally {
                preview.dispose();
            }
            assertNull(renderer.pickObject(79, 63), "Blackness must intercept clicks on masked scenery");
            reset(batch);
            renderer.renderPeek();
            for (ShapeRecord hidden : new ShapeRecord[]{cap, roof, mountain}) {
                verify(batch, never()).draw(eq(hidden.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            }
            verify(batch, times(2)).draw(eq(item.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            verify(batch, never()).draw(any(com.badlogic.gdx.graphics.Texture.class), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            reset(batch);
            renderer.setObserver(4, 4, 0);
            renderer.render();
            verify(batch).draw(eq(roof.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            verify(batch).draw(eq(mountain.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            verify(batch).draw(eq(cap.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            verify(batch, never()).draw(any(com.badlogic.gdx.graphics.Texture.class), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            assertNotNull(renderer.pickObject(79, 63), "Leaving the cave restores picking outside");
        } finally {
            if (renderer != null) {
                renderer.dispose();
            }
            Gdx.graphics = savedGraphics;
            Gdx.gl = savedGl;
            Gdx.gl20 = savedGl20;
            dispose(floor);
            dispose(roof);
            dispose(mountain);
            dispose(cap);
            dispose(item);
        }
    }

    private static ShapeRecord record(int number, byte[] data) {
        return new ShapeRecord(number, 0, data.length, data);
    }

    private static void dispose(ShapeRecord record) {
        for (Frame frame : record.frames) {
            frame.bi.dispose();
        }
    }

    private void checkSave(GameData game, UsecodeWorld world, NpcSimulation sim, UsecodeScheduler scripts) throws Exception {
        Path directory = java.nio.file.Files.createTempDirectory("u7-save");
        Path file = directory.resolve("test.u7save");
        ObjectEntry avatar = world.actor(-356), iolo = world.actor(-1);
        Inventory inventory = new Inventory(game.records, avatar);
        assertTrue(inventory.add(iolo, 7, 644, 0, 0));
        ObjectEntry bag = inventory.create(801, 0, 0);
        bag.owner = iolo;
        bag.inventorySlot = 5;
        iolo.contents.add(bag);
        ObjectEntry item = inventory.create(644, 9, 0);
        item.owner = bag;
        bag.contents.add(item);
        ObjectEntry chest = inventory.create(522, 253, 0);
        assertTrue(scripts.place(chest, 1076, 2215, 0));
        ObjectEntry key = inventory.create(641, 252, 0);
        key.owner = bag;
        bag.contents.add(key);
        assertFalse(world.unlock(chest));
        assertEquals(game.flags[0x3e], 0);
        key.quality = 253;
        assertTrue(scripts.hasItemScript(key));
        Usecode.Session manual = scripts.interact(key);
        assertTrue(manual.selectTarget(ItemInteraction.target(chest)));
        assertEquals(manual.waiting(), Usecode.Wait.DONE, manual.error());
        assertEquals(chest.shapeIndex, 800);
        assertSame(chest.frame, game.records.get(800).frame(0));
        chest.shapeIndex = 522;
        chest.frame = game.records.get(522).frame(0);
        game.flags[0x3e] = 0;
        assertTrue(world.unlock(chest));
        assertEquals(chest.shapeIndex, 800);
        assertSame(chest.frame, game.records.get(800).frame(0));
        assertEquals(game.flags[0x3e], 1);
        assertSame(key.owner, bag);
        assertFalse(world.unlock(chest), "An open chest must not be relocked");

        WorldCollision collision = new WorldCollision(game.regions, game.records);
        DoorInteraction doors = new DoorInteraction(collision, world);
        ObjectEntry door = collision.chunkAt(1071 / 16, 2188 / 16).objects.stream()
                .filter(o -> o.shapeIndex == 376 && ActorMotion.x(o) == 1071 && ActorMotion.y(o) == 2188)
                .findFirst().orElseThrow();
        assertEquals(doors.toggleNearest(1069, 2189, 0, 4), DoorInteraction.Result.CLOSED);
        door.quality = 253;
        door.frameIndex = 11;
        assertEquals(doors.toggleNearest(1069, 2189, 0, 4), DoorInteraction.Result.MAGIC_LOCKED);
        door.frameIndex = 10;
        assertEquals(doors.toggleNearest(1069, 2189, 0, 4), DoorInteraction.Result.OPENED);
        assertEquals(door.frameIndex, 9);
        assertSame(key.owner, bag);
        int coins = inventory.count(world.partyMembers(), 644, -1, -1);
        ObjectEntry dropped = inventory.create(644, 23, 0);
        assertTrue(scripts.place(dropped, 1075, 2214, 0));
        ObjectEntry removed = inventory.create(644, 38, 0);
        assertTrue(scripts.place(removed, 1075, 2214, 0));
        Inventory.detach(removed);
        ObjectEntry mayor = world.actor(-12);
        mayor.contents.clear();
        world.intrinsic(0x21, new Object[]{avatar, 1, 2}, avatar);
        world.intrinsic(0x66, new Object[]{77}, avatar);
        scripts.schedule(iolo, List.of(0x27, 4, 0x52, "Restored"), 1);
        sim.act(.15f);
        try {
            world.weather.set(WorldWeather.FOG, 15, sim.gameMinutes(), null);
            world.setFlag(mayor, 1, true);
            ObjectEntry book = inventory.create(Spellbook.SHAPE, 0, 0);
            assertTrue(inventory.transfer(book, bag));
            assertTrue(book.spellbook.learn(71));
            book.spellbook.bookmark = 71;
            ObjectEntry wand = inventory.create(630, 3, 0);
            assertTrue(inventory.transfer(wand, bag));
            world.intrinsic(0x4b, new Object[]{mayor, 7}, avatar);
            world.intrinsic(0x4c, new Object[]{mayor, avatar}, avatar);
            assertEquals(world.intrinsic(0x41, new Object[]{avatar,
                    ItemInteraction.tile(ActorMotion.x(avatar) + 2, ActorMotion.y(avatar), 0), 630}, wand), 1);
            world.partyMode(world.actor(-1), CombatAI.PROTECT);
            world.actor(-1).npc.autoAid = true;
            world.guardMember(avatar);
            SaveGame snapshot = SaveGame.capture(game, world, sim, scripts, "Trinsic", null);
            sim.scriptedCombat.cancel(avatar);
            Inventory.detach(wand);
            snapshot.write(file);
            Inventory.detach(book);
            item.quality = 1;
            Inventory.detach(dropped);
            assertEquals(SaveGame.metadata(file).name, "Trinsic");
            SaveGame loaded = SaveGame.read(file);
            GameData copy = GameDataLoader.savedGame(game.staticDir, loaded);
            try {
                UsecodeWorld next = new UsecodeWorld(copy.regions, copy.records);
                WorldCollision map = new WorldCollision(copy.regions, copy.records);
                NpcSimulation clock = new NpcSimulation(map, NpcSchedules.load(copy.staticDir.resolve("SCHEDULE.DAT")), next);
                List<String> lines = new java.util.ArrayList<>();
                UsecodeScheduler resumed = new UsecodeScheduler(new Usecode(copy.staticDir.resolve("USECODE")),
                        copy.flags, next, map, (actor, session) -> fail("Unexpected dialogue"), lines::add);
                loaded.restore(next, clock, resumed);
                assertEquals(next.actor(-12).npc.attackMode, 7);
                assertSame(next.oppressor(next.actor(-12)), next.actor(-356));
                clock.scriptedCombat.release(next.actor(-356));
                assertEquals(clock.combat.projectiles.size(), 1);
                assertEquals(loaded.object(wand.objectId).quality, 2);
                clock.combat.projectiles.clear();
                assertTrue(loaded.object(book.objectId).spellbook.knows(71));
                assertEquals(loaded.object(book.objectId).spellbook.bookmark, 71);
                assertEquals(copy.flags, game.flags);
                assertEquals(loaded.object(chest.objectId).shapeIndex, 800);
                assertEquals(loaded.object(door.objectId).frameIndex, 9);
                assertSame(loaded.object(key.objectId).owner, loaded.object(bag.objectId));
                assertEquals(clock.gameMinutes(), sim.gameMinutes());
                assertEquals(next.actor(-1).npc.attackMode, CombatAI.PROTECT);
                assertTrue(next.actor(-1).npc.autoAid);
                assertTrue(next.actor(-356).npc.guarded);
                assertEquals(next.weather.type(), WorldWeather.FOG);
                next.weather.update(clock.gameMinutes() + 15, next.actor(-356));
                assertEquals(next.weather.type(), WorldWeather.CLEAR);
                assertEquals(next.actor(-356).objectId, avatar.objectId);
                assertEquals(ActorMotion.x(next.actor(-356)), ActorMotion.x(avatar));
                assertTrue(next.isParty(next.actor(-1)));
                assertEquals(new Inventory(copy.records, next.actor(-356)).count(next.partyMembers(), 644, -1, -1), coins);
                assertEquals(clock.scheduleType(next.actor(-12)), sim.scheduleType(world.actor(-12)));
                assertTrue(sim.wakeAt(mayor) > sim.elapsedSeconds());
                assertEquals(clock.wakeAt(next.actor(-12)), sim.wakeAt(mayor), .001);
                assertTrue(next.cannotAct(next.actor(-12), false));
                assertTrue(next.actor(-12).contents.isEmpty());
                assertEquals(next.intrinsic(0x20, new Object[]{-356, 1}, avatar),
                        world.intrinsic(0x20, new Object[]{-356, 1}, avatar));
                assertEquals(next.intrinsic(0x65, new Object[]{77}, next.actor(-356)), 0);
                ObjectEntry copiedBag = loaded.object(bag.objectId);
                assertSame(copiedBag.owner, next.actor(-1));
                assertEquals(copiedBag.inventorySlot, 5);
                assertSame(loaded.object(item.objectId).owner, copiedBag);
                assertEquals(copiedBag.contents.get(0).quality, 9);
                assertEquals(ActorMotion.x(loaded.object(dropped.objectId)), 1075);
                assertEquals(removed.objectId, 0);
                assertFalse(loaded.object(dropped.objectId).currentChunk.objects.stream()
                        .anyMatch(o -> o.shapeIndex == 644 && o.quality == 38));
                clock.act(.2f);
                assertFalse(lines.contains("Iolo: Restored"));
                clock.act(.25f);
                assertTrue(lines.contains("Iolo: Restored"), lines.toString());

                ObjectEntry companion = next.actor(-1);
                Usecode.Session conversation = resumed.interact(companion);
                OriginalConversationTest.settle(conversation);
                conversation.choose("leave");
                OriginalConversationTest.settle(conversation);
                conversation.choose("Yes");
                OriginalConversationTest.settle(conversation);
                assertTrue(conversation.choices().contains("go home"), conversation.choices().toString());
                conversation.choose("go home");
                OriginalConversationTest.settle(conversation);
                assertFalse(next.isParty(companion));
                int x = ActorMotion.x(companion), y = ActorMotion.y(companion);
                for (int i = 0; i < 240; i++) clock.act(1f / 60);
                SaveGame trip = SaveGame.capture(copy, next, clock, resumed, "Trip", null);
                SaveGame.Activity activity = trip.world.activities.stream()
                        .filter(a -> a.actor == companion.objectId).findFirst().orElseThrow();
                assertTrue(activity.travel);
                assertEquals(activity.x, 488);
                assertEquals(activity.y, 580);
                assertTrue(x != ActorMotion.x(companion) || y != ActorMotion.y(companion), "Iolo should start walking home");
                trip.write(file);
            } finally {
                copy.dispose();
            }
            SaveGame journey = SaveGame.read(file);
            GameData restored = GameDataLoader.savedGame(game.staticDir, journey);
            try {
                UsecodeWorld state = new UsecodeWorld(restored.regions, restored.records);
                WorldCollision map = new WorldCollision(restored.regions, restored.records);
                NpcSimulation clock = new NpcSimulation(map, NpcSchedules.load(restored.staticDir.resolve("SCHEDULE.DAT")), state);
                UsecodeScheduler scheduler = new UsecodeScheduler(new Usecode(restored.staticDir.resolve("USECODE")),
                        restored.flags, state, map, (actor, session) -> fail("Unexpected dialogue"), line -> {});
                // Older saves can contain the mage's fully transparent cauldron poses.
                ObjectEntry rudyom = state.actor(-74);
                var work = journey.world.activities.stream().filter(a -> a.actor == rudyom.objectId).findFirst().orElseThrow();
                work.type = 21;
                work.phase = 64;
                ActorMotion mage = new ActorMotion(map, rudyom);
                assertTrue(mage.frame(4));
                assertFalse(rudyom.frame.hasVisiblePixels());
                journey.restore(state, clock, scheduler);
                assertTrue(rudyom.frame.hasVisiblePixels());
                for (int facing : new int[]{0, 16, 32, 48}) {
                    for (int pose : new int[]{4, 6}) {
                        mage.schedulePose(facing, pose);
                        assertEquals(rudyom.frameIndex, facing);
                        assertTrue(rudyom.frame.hasVisiblePixels());
                    }
                }
                ObjectEntry companion = state.actor(-1);
                assertFalse(state.isParty(companion));
                int x = ActorMotion.x(companion), y = ActorMotion.y(companion);
                for (int i = 0; i < 240; i++) clock.act(1f / 60);
                assertTrue(x != ActorMotion.x(companion) || y != ActorMotion.y(companion), "Iolo should resume walking home");
                for (int i = 0; i < 9; i++) clock.act(.25f);
                assertFalse(state.asleep(state.actor(-12)), "Saved magical sleep must expire after loading");
                checkSavedUsecode(restored, state, clock, scheduler);
            } finally {
                restored.dispose();
            }
        } finally {
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(directory);
        }
    }

}
