package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.Input.Buttons;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.Vector2;
import java.io.IOException;
import com.badlogic.gdx.scenes.scene2d.ui.Dialog;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.ui.Button;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Slider;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.badlogic.gdx.utils.viewport.Viewport;
import ultima7.GameData.ObjectEntry;
import static ultima7.GameData.MAP_TILE_HEIGHT;
import static ultima7.GameData.TILE_DIM;
import static ultima7.Ultima7.MAP_VIEWPORT_DIM;

public class GameScreen extends InputAdapter implements Screen {

    private final Stage stage;
    private final Viewport viewport = new ScreenViewport();
    private final OrthographicCamera camera;
    private final Vector3 mapPixelCoords = new Vector3();
    private final ItemInteraction clicks = new ItemInteraction();

    private final U7MapRenderer renderer;
    private final Batch batch;
    private final GameFrame frame;
    private final Label clock = GameFrame.headingLabel(Ultima7.SKIN, "");
    private final Label panelTitle = GameFrame.headingLabel(Ultima7.SKIN, "Party");
    private final Table panelHeading = GameFrame.heading(Ultima7.SKIN, panelTitle);
    private int displayedMinute = -1, displayedWeather = -1;
    private static final String[] WEATHER_LABELS = {"", "Snow", "Storm", "Magical sparkles", "Fog", "Overcast", "Clouds"};
    private final Label characterName = new Label("", Ultima7.SKIN, "hud");
    private final ConversationPanel conversation;
    private final UsecodeScheduler scripts;
    private final UsecodeWorld usecodeWorld;
    private final java.util.function.Consumer<UsecodeWorld.Outcome> ending;
    private final NpcSimulation npcSimulation;
    private final CombatControls tactics;
    private final AvatarStatus avatarStatus;
    private final Table combatPanel = new Table();
    private final Label combatMode = new Label("", Ultima7.SKIN, "section");
    private final Vector3 marker = new Vector3();
    private static final Color WALK_MARKER = new Color(0x39ff14ff);

    private final Label[] impacts = new Label[10];
    private final ObjectEntry[] impactTargets = new ObjectEntry[impacts.length];
    private final double[] impactTimes = new double[impacts.length];
    private final CombatSounds combatSounds;
    private final GameMusic music;
    private final AmbientSounds ambience;
    private final GuardianSpeech guardianSpeech;
    private final java.util.ArrayDeque<String> progressNotices = new java.util.ArrayDeque<>();
    private int nextImpact;
    private boolean pauseHeld;
    private boolean worldSuspended;
    private ClothMapView clothMap;
    private ReadingView reading;
    private SignView sign;
    private Usecode.Session readingSession;
    private PartyChoiceDialog partyChoice;
    private SpellbookDialog spellbook;
    private SpellCasting aiming;
    private int aimedSpell;

    private boolean targeting() {
        return aiming != null || conversation.targeting();
    }

    private void selectTarget(Object selection) {
        if (aiming == null) {
            conversation.selectTarget(selection);
            return;
        }
        SpellCasting magic = aiming;
        aiming = null;
        if (!(selection instanceof java.util.List)) {
            return;
        }
        var click = Usecode.list(selection);
        ObjectEntry item = click.get(0) instanceof ObjectEntry ? (ObjectEntry) click.get(0) : null;
        int x = Usecode.integer(click.get(1)), y = Usecode.integer(click.get(2)), z = Usecode.integer(click.get(3));
        if (tactics.paused()) {
            if (item == null) {
                tactics.queueTile(magic, aimedSpell, x, y, z);
            } else {
                tactics.queueSpell(magic, aimedSpell, item);
            }
        } else {
            String error = item == null ? magic.castAt(aimedSpell, x, y, z) : magic.cast(aimedSpell, item);
            if (error != null) {
                log(error);
            }
        }
    }
    private final ObjectEntry avatar;
    private final Inventory inventory;
    private final ItemNames itemNames;
    private final Image dragPreview = new Image();
    private ObjectEntry dragCandidate;
    private boolean dragging;
    private int dragPointer = -1;
    private float dragStartX, dragStartY;
    private InventoryDialog inventoryDialog;
    private final TextButton shipButton = new TextButton("", Ultima7.SKIN);
    private boolean shipKeyHeld;
    private final Label torchStatus = new Label("", Ultima7.SKIN, "section");
    private boolean torchHeld;
    private float torchRefresh;
    private StatsDialog stats;
    private boolean statsKeyHeld;
    private boolean inventoryKeyHeld;
    private final Viewport mapViewPort;

    private static final float unitScale = 2.0f;

    private static final int BUTTON_SPACING = 54;
    private static final int MAP_SCREEN_X = 32;
    private static final int MAP_SCREEN_Y = 80;
    private static final int POINTER_X = TILE_DIM * 52;
    private static final int POINTER_Y = TILE_DIM * 56;
    static final int VIEW_TILES = (int) (MAP_VIEWPORT_DIM / (TILE_DIM * unitScale));
    static final int OFFSCREEN_RADIUS = 2 + (int) (Math.max(Math.max(POINTER_X, POINTER_Y), MAP_VIEWPORT_DIM - Math.min(POINTER_X, POINTER_Y)) / (TILE_DIM * unitScale));
    private final PlayerMovement movement;
    private final WorldCollision collision;
    private final MovementCursor movementCursor;
    private final DoorInteraction doors;
    private final PortcullisInteraction portcullises;
    private final Moongates moongates;
    private final GameData game;
    private final AreaPeek peek;
    private final SpellSprites spellSprites;
    private final Vector2 mouseUi = new Vector2();
    private final Vector2 mouseWorld = new Vector2();
    private boolean mouseInMap;
    private boolean useKeyHeld;
    private boolean goToKeyHeld;
    private GoToDialog goTo;

    private final SaveGameDialog.Load loader;
    private SaveGameDialog saves;
    private int saveRequest;

    GameScreen(GameData game, GameMusic music, SaveGame saved, SaveGameDialog.Load loader,
            java.util.function.Consumer<UsecodeWorld.Outcome> ending) {
        this.ending = ending;
        this.loader = loader;
        this.game = game;
        this.music = music;
        collision = new WorldCollision(game.regions, game.records);
        avatar = findAvatar();
        inventory = new Inventory(game.records, avatar);
        usecodeWorld = new UsecodeWorld(game.regions, inventory);
        usecodeWorld.onProgress(progressNotices::addLast);

        try {
            npcSimulation = new NpcSimulation(collision, NpcSchedules.load(game.staticDir.resolve("SCHEDULE.DAT")), usecodeWorld);
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException("Unable to load original NPC schedules", exception);
        }

        try {
            scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")), game.flags,
                    usecodeWorld, collision, this::presentScript, this::log);
            scripts.setMusic(music);
            scripts.displayMap = this::openClothMap;
            if (saved != null) {
                saved.restore(usecodeWorld, npcSimulation, scripts);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load Usecode", exception);
        }

        avatarStatus = new AvatarStatus(avatar, usecodeWorld, npcSimulation, progressNotices::addLast);
        frame = new GameFrame(game.whitePixel());
        peek = new AreaPeek(game, MAP_VIEWPORT_DIM, unitScale);
        scripts.viewTile = peek::showArea;
        scripts.wizardEye = ticks -> peek.showFor(ticks * .15f);
        spellSprites = new SpellSprites(game);
        scripts.viewArea = tile -> peek.showCrystalBall(tile, spellSprites.crystalBallBorder());
        usecodeWorld.spriteEffect = (anchor, args) -> spellSprites.start(anchor, args, npcSimulation.elapsedSeconds());
        int avatarHeight = game.records.get(avatar.shapeIndex).get3dHeight();
        movement = new PlayerMovement(collision, Math.max(1, avatarHeight), avatar);
        tactics = new CombatControls(usecodeWorld, npcSimulation, movement, collision, this::log);
        doors = new DoorInteraction(collision, usecodeWorld);
        portcullises = new PortcullisInteraction(collision, game.flags);
        try {
            itemNames = new ItemNames(game.staticDir.resolve("TEXT.FLX"), game.records);
            moongates = new Moongates(game.regions, collision, game.flags);
            movementCursor = new MovementCursor(game.staticDir.resolve("POINTERS.SHP"),
                    game.dayPalette());
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load walking cursors or moongate state", exception);
        }
        batch = new SpriteBatch();

        stage = new Stage(viewport);
        Table clockHeading = GameFrame.heading(Ultima7.SKIN, clock);
        clockHeading.setBounds(MAP_SCREEN_X, MAP_SCREEN_Y + MAP_VIEWPORT_DIM + 10, MAP_VIEWPORT_DIM, 52);
        stage.addActor(clockHeading);
        stage.addActor(panelHeading);
        torchStatus.setTouchable(Touchable.disabled);
        torchStatus.setColor(GameFrame.GOLD);
        torchStatus.setPosition(MAP_SCREEN_X + 12, MAP_SCREEN_Y + 12);
        torchStatus.setVisible(false);
        stage.addActor(torchStatus);
        shipButton.setName("ship-control");
        shipButton.setBounds(MAP_SCREEN_X + MAP_VIEWPORT_DIM - 222, MAP_SCREEN_Y + 12, 210, 38);
        shipButton.setVisible(false);
        addMapButton(shipButton, Keys.S, this::useShip);

        for (int i = 0; i < impacts.length; i++) {
            Label label = new Label("", Ultima7.SKIN, "section");
            Label.LabelStyle style = new Label.LabelStyle(label.getStyle());
            style.background = Ultima7.SKIN.newDrawable("white", new Color(0x121212db));
            label.setStyle(style);
            label.setTouchable(Touchable.disabled);
            label.setVisible(false);
            impacts[i] = label;
            stage.addActor(label);
        }

        combatSounds = new CombatSounds(game, Gdx.audio);
        ambience = new AmbientSounds(collision, combatSounds);
        guardianSpeech = new GuardianSpeech(game.staticDir, Gdx.audio);
        usecodeWorld.voice = track -> guardianSpeech.play(track, music.effectsVolume());
        npcSimulation.combat.onSound(id -> combatSounds.play(id, music.effectsVolume()));
        npcSimulation.combat.onImpact(this::showImpact);
        combatPanel.setTouchable(Touchable.disabled);
        combatPanel.setBackground(Ultima7.SKIN.newDrawable("white", new Color(0x262522f5)));
        combatMode.setAlignment(com.badlogic.gdx.utils.Align.center);
        combatPanel.add(combatMode).pad(4, 12, 4, 12);
        stage.addActor(combatPanel);

        addMapButton("open-save", new Image(new DiskIcon()), MAP_SCREEN_X, Keys.F3,
                () -> requestSave(usecodeWorld.cannotAct(avatar, false) ? Keys.F3 : Keys.F2));
        addMapButton("open-inventory", new Image(game.records.get(801).frame(0).texture), MAP_SCREEN_X + BUTTON_SPACING, Keys.I, this::openInventory);
        addMapButton("open-goto", new Image(game.records.get(178).frame(0).texture), MAP_SCREEN_X + 2 * BUTTON_SPACING, Keys.G, this::openGoTo);
        addMapButton("open-stats", new Image(game.records.get(675).frame(11).texture), MAP_SCREEN_X + 3 * BUTTON_SPACING, Keys.Z, this::openStats);
        addMapButton("open-spellbook", new Image(game.records.get(Spellbook.SHAPE).frame(0).texture), MAP_SCREEN_X + 4 * BUTTON_SPACING, Keys.B, this::openSpellbook);

        stage.addActor(bottomControls(Ultima7.SKIN, music, () -> combatSounds.play(CombatSounds.SWING, music.effectsVolume())));

        try {
            conversation = new ConversationPanel(game.dayPalette(), Ultima7.SKIN, stage, game.staticDir, scripts, usecodeWorld);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load original conversations", exception);
        }

        stage.addActor(conversation);
        npcSimulation.pauseWhen(() -> usecodeWorld.recovering ? interfacePaused() : worldPaused());
        stage.addAction(npcSimulation);
        initializeHoverAndDrag();

        camera = new OrthographicCamera(Ultima7.MAP_VIEWPORT_DIM, Ultima7.MAP_VIEWPORT_DIM);

        mapViewPort = new ScreenViewport(camera);

        renderer = new U7MapRenderer(game, unitScale);
        renderer.setInvisible(actor -> (usecodeWorld.objectFlags(actor) & 1) != 0,
                actor -> actor == avatar || usecodeWorld.isParty(actor));

        SequenceAction seq2 = Actions.action(SequenceAction.class);
        seq2.addAction(Actions.delay(PlayerMovement.STEP_SECONDS));
        seq2.addAction(Actions.run(new AvatarMovementTimer()));
        stage.addAction(Actions.forever(seq2));

        moongates.arrived(movement.getX(), movement.getY(), movement.getLift());
        scripts.onTeleport(() -> {
            movement.syncFromScript();
            movementCursor.reset();
            clicks.reset();
            moongates.arrived(movement.getX(), movement.getY(), movement.getLift());
            updateMapPixelCoords();
        });
        updateMapPixelCoords();

    }

    private void presentScript(ObjectEntry caller, Usecode.Session session) {
        movement.clearInput();
        movementCursor.reset();
        conversation.present(caller, session, true);
    }

    private boolean scriptControlsAvatar() {
        return usecodeWorld.cameraActor != null || scriptedActivity() || usecodeWorld.cannotAct(avatar, false);
    }

    private boolean scriptedActivity() {
        return avatar.hidden || scripts.controls(avatar) && !(scripts.casting(avatar) && usecodeWorld.onDeck(avatar))
                || npcSimulation.resting()
                || scripts.controls(usecodeWorld.barges.under(avatar));
    }

    private void updateShipButton() {
        BargeSystem boats = usecodeWorld.barges;
        ObjectEntry part = interfacePaused() || tactics.paused() || usecodeWorld.isDead(avatar) ? null : boats.shipControl();
        shipButton.setVisible(part != null);
        if (part == null) {
            return;
        }
        boolean seating = boats.boardingShip();
        shipButton.setDisabled(seating || scriptControlsAvatar());
        shipButton.setText(seating ? "Taking seats..." : part.shapeIndex == 781 ? "Lower plank (S)"
                : part.shapeIndex == 150 ? "Board ship (S)" : boats.driving() ? "Stop sailing (S)" : "Set sail (S)");
    }

    private void useShip() {
        BargeSystem boats = usecodeWorld.barges;
        ObjectEntry part = boats.shipControl();
        if (part == null || boats.boardingShip() || tactics.paused() || scriptControlsAvatar()) {
            return;
        }
        movement.clearInput();
        tactics.cancel(avatar);
        if (part.shapeIndex == 150) {
            if (!boats.walkAboard(part, tactics)) {
                log("Walk across the gangplank onto the deck.");
            }
            return;
        }
        String error = activateItem(inventory, part, ItemInteraction.Action.SCRIPT);
        if (error != null) {
            log(error);
        } else if (part.shapeIndex == 251 && boats.boardingShip()) {
            log("Taking seats. Steer with the arrow keys or right-click.");
        }
    }

    static boolean recoveryShortcut(int key) {
        return key == Keys.I || key == Keys.Z || key == Keys.F3 || key == Keys.F9;
    }

    private boolean canUseShortcut(int key) {
        return !scriptedActivity() && !usecodeWorld.isDead(avatar)
                && (recoveryShortcut(key) || !usecodeWorld.cannotAct(avatar, false));
    }

    private void addMapButton(String name, Image icon, int left, int key, Runnable action) {
        addMapButton(mapButton(Ultima7.SKIN, name, icon, left), key, action);
    }

    private void addMapButton(Button button, int key, Runnable action) {
        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                if (!interfacePaused() && canUseShortcut(key)) {
                    action.run();
                }
            }
        });
        stage.addActor(button);
    }

    static Table bottomControls(Skin skin, GameMusic music, Runnable preview) {
        Table control = new Table();
        control.setFillParent(true);
        control.setTouchable(Touchable.childrenOnly);
        control.bottom().right().padRight(24).padBottom(6).padLeft(MAP_SCREEN_X + 5 * BUTTON_SPACING);
        addVolumeSlider(control, skin, "Music", "music-volume", music.volume(), music::setVolume);
        control.row();
        Slider effects = addVolumeSlider(control, skin, "Effects", "effects-volume", music.effectsVolume(), music::setEffectsVolume);
        effects.addListener(new InputListener() {
            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, int button) {
                return button == Buttons.LEFT;
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, int button) {
                if (!event.isTouchFocusCancel()) {
                    preview.run();
                }
            }
        });
        return control;
    }

    private static Slider addVolumeSlider(Table control, Skin skin, String label, String name, float volume, java.util.function.Consumer<Float> change) {
        var style = new Slider.SliderStyle();
        style.background = skin.newDrawable("white", new Color(0x534b40ff));
        style.background.setMinHeight(4);
        style.knobBefore = skin.newDrawable("white", GameFrame.BRASS);
        style.knobBefore.setMinHeight(4);
        style.knob = skin.newDrawable("white", GameFrame.GOLD);
        style.knob.setMinWidth(8);
        style.knob.setMinHeight(14);
        Slider slider = new Slider(0, 100, 1, false, style);
        slider.setName(name);
        slider.setValue(Math.round(volume * 100));
        slider.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                change.accept(slider.getValue() / 100f);
            }
        });
        control.add(new Label(label, new Label.LabelStyle(skin.getFont("medium16"), GameFrame.TEXT))).right().padRight(12);
        control.add(slider).minWidth(60).prefWidth(130).height(25);
        return slider;
    }

    private static Button mapButton(Skin skin, String name, Image icon, int left) {
        Button button = new Button(skin, "blue");
        button.setName(name);
        button.setBounds(left, 8, 46, 46);
        icon.setScaling(Scaling.fit);
        button.add(icon).size(32);
        return button;
    }

    private void initializeHoverAndDrag() {
        characterName.setName("character-hover-name");
        characterName.setTouchable(Touchable.disabled);
        Label.LabelStyle hoverStyle = new Label.LabelStyle(characterName.getStyle());
        hoverStyle.fontColor = GameFrame.GOLD;
        hoverStyle.background = Ultima7.SKIN.newDrawable("white", new Color(0x211f1df5));
        hoverStyle.background.setPadding(5, 10, 5, 10);
        characterName.setStyle(hoverStyle);
        characterName.setVisible(false);
        stage.addActor(characterName);
        dragPreview.setTouchable(Touchable.disabled);
        dragPreview.setVisible(false);
        stage.addActor(dragPreview);
    }

    private ObjectEntry findAvatar() {
        for (GameData.Region[] row : game.regions) {
            for (GameData.Region region : row) {
                if (region == null) {
                    continue;
                }
                for (GameData.Chunk[] chunks : region.chunks) {
                    for (GameData.Chunk chunk : chunks) {
                        if (chunk == null) {
                            continue;
                        }
                        for (ObjectEntry object : chunk.objects) {
                            if (object.npc != null && object.npc.id == 0) {
                                return object;
                            }
                        }
                    }
                }
            }
        }
        throw new IllegalStateException("The original NPC roster has no placed Avatar");
    }

    @Override
    public void show() {
        worldSuspended = false;
        Gdx.input.setInputProcessor(new InputMultiplexer(this, stage));
    }

    @Override
    public void hide() {
        suspendWorld();
        conversation.close();
    }

    @Override
    public void pause() {
        suspendWorld();
    }

    private void suspendWorld() {
        ambience.stop();
        worldSuspended = true;
        pauseHeld = false;
        if (spellbook != null) {
            spellbook.dismiss();
        }
        dismissReading();
        dismissClothMap();
        cancelDrag();
        dismissInventory();
        inventoryKeyHeld = false;
        dismissGoTo();
        goToKeyHeld = false;
        peek.dismiss();
        movement.clearInput();
        useKeyHeld = false;
        clicks.reset();
        movementCursor.reset();
    }

    @Override
    public void resume() {
        worldSuspended = false;
    }

    static void tileToWorld(Vector3 target, int x, int y, int lift, float scale) {
        float liftPixels = lift * TILE_DIM * scale / 2;
        target.set(x * TILE_DIM * scale - liftPixels,
                (MAP_TILE_HEIGHT - y - 1) * TILE_DIM * scale + liftPixels, lift);
    }

    private void updateMapPixelCoords() {
        tileToWorld(mapPixelCoords, movement.getX(), movement.getY(), movement.getLift(), unitScale);
    }

    @Override
    public void resize(int width, int height) {
        viewport.update(width, height, true);
        mapViewPort.update(width, height, false);
        if (spellbook != null) {
            spellbook.centerOn(stage);
        }
        if (partyChoice != null) {
            partyChoice.centerOn(stage);
        }
        if (stats != null) {
            stats.fit(stage);
        }
        if (goTo != null) {
            goTo.centerOn(stage);
        }
        if (inventoryDialog != null) {
            inventoryDialog.centerOn(stage);
        }
        if (clothMap != null) {
            clothMap.fit(viewport.getWorldWidth(), viewport.getWorldHeight());
        }
        if (reading != null) {
            reading.fit(viewport.getWorldWidth(), viewport.getWorldHeight());
        }
        if (sign != null) {
            sign.fit(viewport.getWorldWidth(), viewport.getWorldHeight());
        }
    }

    static String clockText(int minute, int weather) {
        int hour = minute / 60 % 24;
        String time = String.format(java.util.Locale.ROOT, "%d:%02d %s", hour % 12 == 0 ? 12 : hour % 12,
                minute % 60, hour < 12 ? "AM" : "PM");
        return weather == WorldWeather.CLEAR ? time : time + "   |   " + WEATHER_LABELS[weather];
    }

    @Override
    public void render(float delta) {
        if (usecodeWorld.outcome != null && !conversation.isOpen()) {
            UsecodeWorld.Outcome outcome = usecodeWorld.outcome;
            usecodeWorld.outcome = null;
            if (outcome == UsecodeWorld.Outcome.RESTART) {
                try {
                    loader.open(null);
                } catch (IOException failure) {
                    log("Could not restart the game. " + failure.getMessage());
                }
            } else {
                ending.accept(outcome);
            }
            return;
        }

        // A conversation owns the transcript until it closes.
        while (!conversation.isOpen() && !progressNotices.isEmpty()) {
            log(progressNotices.removeFirst());
        }

        Gdx.gl.glClearColor(0, 0, 0, 0);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        if (renderer == null) {
            return;
        }

        peek.checkHeld(Gdx.input.isKeyPressed(AreaPeek.KEY));
        if (!worldPaused() && portcullises.update(delta, movement.getX(), movement.getY(), movement.getLift(), movement.getHeight())) {
            log(PortcullisInteraction.Result.BLOCKED.message);
        }
        stage.act(delta);
        if (readingSession == null && conversation.reading() != null) {
            readingSession = conversation.reading();
            showReadingSession();
        }
        if (movement.getX() != ActorMotion.x(avatar) || movement.getY() != ActorMotion.y(avatar)
                || movement.getLift() != avatar.tz) {
            movement.syncFromScript();
            updateMapPixelCoords();
        }

        ScriptedCombat effects = npcSimulation.scriptedCombat;
        effects.quake = Math.max(0, effects.quake - delta);
        effects.flash = Math.max(0, effects.flash - delta);
        ObjectEntry observer = usecodeWorld.cameraActor;
        if (observer == null || observer.currentChunk == null) {
            observer = avatar;
            usecodeWorld.cameraActor = null;
            updateMapPixelCoords();
        } else {
            tileToWorld(mapPixelCoords, ActorMotion.x(observer), ActorMotion.y(observer), observer.tz, unitScale);
        }
        float shake = Math.min(1, effects.quake * 10) * 3;
        camera.position.set(
                mapPixelCoords.x + camera.viewportWidth / 2 - POINTER_X + shake * (float) Math.sin(effects.quake * 75),
                mapPixelCoords.y + camera.viewportHeight / 2 - POINTER_Y + shake * (float) Math.sin(effects.quake * 97),
                0);

        camera.update();

        renderer.setView(camera.combined,
                camera.position.x - camera.viewportWidth / 2 + MAP_SCREEN_X,
                camera.position.y - camera.viewportHeight / 2 + MAP_SCREEN_Y,
                MAP_VIEWPORT_DIM, MAP_VIEWPORT_DIM);

        renderer.setObserver(ActorMotion.x(observer), ActorMotion.y(observer), observer.tz);
        int minute = npcSimulation.gameMinutes();
        int weather = usecodeWorld.weather.type();
        if (minute != displayedMinute || weather != displayedWeather) {
            clock.setText(clockText(minute, weather));
            displayedMinute = minute;
            displayedWeather = weather;
        }
        renderer.setAtmosphere(usecodeWorld.weather, minute, npcSimulation.elapsedSeconds());
        renderer.selectActors(interfacePaused() || tactics.member == avatar ? null : tactics.member, interfacePaused() ? null : tactics.target);
        renderer.render(Gdx.input.isKeyPressed(Keys.TAB) && !worldPaused());
        if (!worldSuspended) {
            ambience.update(delta, ActorMotion.x(observer), ActorMotion.y(observer), observer.tz,
                    minute / 60 % 24, weather, renderer.isObserverInside(), renderer.isObserverInDungeon(),
                    music.isPlaying(), music.effectsVolume());
        }
        updateMapHover(Gdx.input.getX(), Gdx.input.getY());
        Rectangle panel = GameFrame.panelBounds(viewport.getWorldWidth(), viewport.getWorldHeight(), MAP_SCREEN_X, MAP_SCREEN_Y, MAP_VIEWPORT_DIM);
        conversation.fit(panel);
        panelTitle.setText(conversation.heading());
        panelHeading.setVisible(conversation.isVisible());
        panelHeading.setBounds(panel.x, panel.y + panel.height + 10, panel.width, 52);

        batch.setProjectionMatrix(stage.getCamera().combined);
        batch.begin();

        frame.draw(batch, viewport.getWorldWidth(), viewport.getWorldHeight(), MAP_SCREEN_X, MAP_SCREEN_Y, MAP_VIEWPORT_DIM, panel);
        spellSprites.draw(batch, npcSimulation.elapsedSeconds(), POINTER_X - mapPixelCoords.x, POINTER_Y - mapPixelCoords.y,
                unitScale, MAP_SCREEN_X, MAP_SCREEN_Y, MAP_VIEWPORT_DIM);
        drawCombat();

        if (npcSimulation.darkness() > 0) {
            batch.setColor(0, 0, 0, npcSimulation.darkness());
            batch.draw(game.whitePixel(), MAP_SCREEN_X, MAP_SCREEN_Y, MAP_VIEWPORT_DIM, MAP_VIEWPORT_DIM);
            batch.setColor(Color.WHITE);
        }
        if (effects.flash > 0) {
            batch.setColor(1, 1, 1, Math.min(.65f, effects.flash * 4));
            batch.draw(game.whitePixel(), MAP_SCREEN_X, MAP_SCREEN_Y, MAP_VIEWPORT_DIM, MAP_VIEWPORT_DIM);
            batch.setColor(Color.WHITE);
        }
        batch.end();

        updateShipButton();
        torchStatus.setVisible(scripts.partyTorch.active() && !interfacePaused());
        if (torchStatus.isVisible() && (torchRefresh -= delta) <= 0) {
            torchRefresh = .5f;
            torchStatus.setText("Torch (T)   " + scripts.partyTorch.remaining() + " left");
            torchStatus.pack();
        }
        stage.draw();
        if (targeting() && (mouseInMap || inventoryDialog != null)) {
            batch.begin();
            batch.setColor(Color.CYAN);
            batch.draw(game.whitePixel(), mouseUi.x - 8, mouseUi.y - 1, 16, 2);
            batch.draw(game.whitePixel(), mouseUi.x - 1, mouseUi.y - 8, 2, 16);
            batch.setColor(Color.WHITE);
            batch.end();
        }
        peek.render(batch, viewport.getWorldWidth(), viewport.getWorldHeight(), delta,
                movement.getX(), movement.getY(), movement.getLift());
        if (saveRequest != 0) {
            handleSaveRequest();
        }
    }

    @Override
    public boolean keyDown(int keycode) {
        if (peek.viewingCrystalBall()) {
            if (keycode == Keys.ESCAPE || keycode == Keys.ENTER || keycode == Keys.SPACE) {
                peek.dismiss();
            }
            return true;
        }
        if (conversation.choosingBook()) {
            return conversation.keyDown(keycode);
        }
        if (inventoryDialog != null && inventoryDialog.searching() && partyChoice == null
                && reading == null && sign == null && clothMap == null) {
            return inventoryDialog.searchKey(keycode);
        }
        if (targeting()) {
            if (inventoryDialog != null && keycode != Keys.ESCAPE && keycode != Keys.I) {
                return inventoryDialog.shortcut(keycode);
            }
            if (keycode == Keys.ESCAPE) {
                dismissInventory();
                selectTarget(0);
            } else if (keycode == Keys.I && !inventoryKeyHeld) {
                inventoryKeyHeld = true;
                if (inventoryDialog == null) {
                    openInventory();
                } else {
                    dismissInventory();
                }
            }
            return true;
        }
        if (spellbook != null) {
            spellbook.keyDown(keycode);
            return true;
        }
        if (stats != null) {
            if (keycode != Keys.Z || !statsKeyHeld) {
                if (keycode == Keys.Z) {
                    statsKeyHeld = true;
                }
                dismissStats();
            }
            return true;
        }
        if (partyChoice != null) {
            if (keycode == Keys.ESCAPE) {
                cancelChoice();
            }
            return true;
        }
        if (keycode == Keys.F2 || keycode == Keys.F3 || keycode == Keys.F5 || keycode == Keys.F9) {
            requestSave(keycode);
            return true;
        }
        if (keycode == Keys.ESCAPE && usecodeWorld.cameraActor != null && !interfacePaused()) {
            usecodeWorld.cameraActor = null;
            return true;
        }
        if (usecodeWorld.isDead(avatar) && !conversation.isOpen()) {
            return true;
        }
        if (sign != null) {
            return sign.keyDown(keycode);
        }
        if (reading != null) {
            return reading.keyDown(keycode);
        }
        if (clothMap != null) {
            if (keycode == Keys.ESCAPE || keycode == Keys.ENTER || keycode == Keys.SPACE) {
                dismissClothMap();
            }
            return true;
        }
        if (inventoryDialog != null) {
            if (keycode == Keys.ESCAPE && inventoryDialog.isItemDragging()) {
                inventoryDialog.cancelDrag();
                return true;
            }
            if (keycode == Keys.ESCAPE || keycode == Keys.I && !inventoryKeyHeld) {
                if (keycode == Keys.I) {
                    inventoryKeyHeld = true;
                }
                dismissInventory();
                return true;
            }
            return inventoryDialog.shortcut(keycode);
        }
        if (goTo != null) {
            if (keycode == Keys.ESCAPE) {
                dismissGoTo();
                return true;
            }
            if (keycode == Keys.ENTER || keycode == Keys.NUMPAD_ENTER) {
                goTo.submit();
                return true;
            }
            return false; // Let the modal stage handle typing, Tab, and field cursor keys.
        }
        if (conversation.isOpen() && npcSimulation.resting()) {
            return conversation.keyDown(keycode);
        }
        if (conversation.requiresResponse()) {
            return conversation.keyDown(keycode);
        }
        if (!interfacePaused() && (!scriptControlsAvatar() || tactics.paused() || scripts.casting(avatar))) {
            if (keycode == Keys.SPACE) {
                if (!pauseHeld) {
                    tactics.togglePause();
                }
                pauseHeld = true;
                return true;
            }
            if (keycode == Keys.ESCAPE && (tactics.active || tactics.paused() || tactics.order(avatar) != null)) {
                tactics.clearSelection();
                return true;
            }
        }
        if (!conversation.isOpen() && !canUseShortcut(keycode)) {
            return true;
        }
        if (keycode == Keys.S && !interfacePaused() && shipButton.isVisible()) {
            if (!shipKeyHeld) {
                useShip();
            }
            shipKeyHeld = true;
            return true;
        }
        if (keycode == Keys.T && !interfacePaused()) {
            if (!torchHeld) {
                torchRefresh = 0;
                log(scripts.partyTorch.toggle());
            }
            torchHeld = true;
            return true;
        }
        if (keycode == Keys.B && !interfacePaused()) {
            openSpellbook();
            return true;
        }
        if (keycode == Keys.I && !conversation.isOpen()) {
            if (!inventoryKeyHeld) {
                inventoryKeyHeld = true;
                openInventory();
            }
            return true;
        }
        if (dragCandidate != null && keycode == Keys.ESCAPE) {
            cancelDrag();
            return true;
        }
        if (keycode == Keys.G) {
            if (!goToKeyHeld) {
                goToKeyHeld = true;
                openGoTo();
            }
            return true;
        }
        if (conversation.isOpen()) {
            if (conversation.keyDown(keycode)) {
                return true;
            }
            // Text fields and topic buttons receive stage events; map actions stay paused.
            return arrowDirection(keycode) != null || keycode == Keys.E || keycode == AreaPeek.KEY;
        }
        if (keycode == Keys.Z) {
            if (!statsKeyHeld && !interfacePaused()) {
                statsKeyHeld = true;
                openStats();
            }
            return true;
        }
        if (peek.isVisible() && keycode == Keys.ESCAPE) {
            peek.dismiss();
            return true;
        }
        if (peek.keyDown(keycode)) {
            cancelDrag();
            movement.clearInput();
            useKeyHeld = false;
            clicks.reset();
            return true;
        }
        if (peek.isVisible()) {
            return true;
        }
        if (tactics.paused()) {
            return true;
        }
        if (keycode == Keys.E) {
            if (!useKeyHeld) {
                useKeyHeld = true;
                log(doors.toggleNearest(movement.getX(), movement.getY(), movement.getLift(), movement.getHeight()).message);
            }
            return true;
        }
        Direction direction = arrowDirection(keycode);
        if (direction == null) {
            return false;
        }
        if (!usecodeWorld.onDeck(avatar) || tactics.order(avatar) != null) {
            tactics.cancel(avatar);
        }
        movement.press(direction);
        return true;
    }

    @Override
    public boolean keyUp(int keycode) {
        if (keycode == Keys.S) {
            shipKeyHeld = false;
        }
        if (keycode == Keys.T) {
            torchHeld = false;
        }
        if (keycode == Keys.SPACE) {
            pauseHeld = false;
        }
        if (keycode == Keys.Z) {
            statsKeyHeld = false;
            return stats != null;
        }
        if (keycode == Keys.I) {
            inventoryKeyHeld = false;
            return true;
        }
        if (keycode == Keys.G) {
            goToKeyHeld = false;
        }
        if (goTo != null) {
            return false;
        }
        if (peek.keyUp(keycode)) {
            return true;
        }
        if (keycode == Keys.E) {
            useKeyHeld = false;
            return true;
        }
        Direction direction = arrowDirection(keycode);
        if (direction == null) {
            return false;
        }
        movement.release(direction);
        return true;
    }

    private static Direction arrowDirection(int keycode) {
        switch (keycode) {
            case Keys.UP:
                return Direction.NORTH;
            case Keys.DOWN:
                return Direction.SOUTH;
            case Keys.RIGHT:
                return Direction.EAST;
            case Keys.LEFT:
                return Direction.WEST;
            default:
                return null;
        }
    }

    private void openStats() {
        movement.clearInput();
        movementCursor.reset();
        useKeyHeld = false;
        clicks.reset();
        stats = new StatsDialog(Ultima7.SKIN, usecodeWorld, id -> conversation.portraitTexture(id, 0), this::dismissStats);
        stats.show(stage, null);
        stats.fit(stage);
    }

    private void dismissStats() {
        stats.hide(null);
        stats = null;
    }

    private void openGoTo() {
        cancelDrag();
        conversation.close();
        peek.dismiss();
        movement.clearInput();
        movementCursor.reset();
        useKeyHeld = false;
        clicks.reset();
        goTo = new GoToDialog(game, Ultima7.SKIN, movement.getX(), movement.getY(),
                npcSimulation.carpetDestination(), (x, y, lift, boardCarpet) -> {
            if (boardCarpet) {
                if (!npcSimulation.teleportToCarpet()) {
                    return false;
                }
                movement.syncFromScript();
            } else {
                movement.clearInput();
                movement.setPosition(x, y, lift);
                tactics.reset();
                npcSimulation.teleportCompanions();
            }
            moongates.arrived(movement.getX(), movement.getY(), movement.getLift());
            updateMapPixelCoords();
            log(boardCarpet ? "Party seated on the Magic Carpet." : "Teleported.");
            return true;
        }, () -> goTo = null);
        goTo.open(stage);
    }

    private void dismissGoTo() {
        if (goTo != null) {
            goTo.dismiss();
        }
    }

    private void openSpellbook() {
        openSpellbook(null);
    }

    private void openSpellbook(ObjectEntry book) {
        var books = SpellCasting.books(inventory, usecodeWorld.partyMembers());
        int initial = 0;
        while (initial < books.size() && book != null && books.get(initial) != book) {
            initial++;
        }
        if (initial == books.size()) {
            log("No accessible spellbook in the party.");
            return;
        }
        movement.clearInput();
        movementCursor.reset();
        characterName.setVisible(false);
        clicks.reset();
        useKeyHeld = false;
        try {
            spellbook = new SpellbookDialog(game, Ultima7.SKIN, inventory, usecodeWorld, scripts, books,
                    id -> conversation.portraitTexture(id, 0), () -> spellbook = null);
            if (tactics.paused()) {
                spellbook.queueWith(tactics);
            }
            dismissInventory();
            spellbook.chooseWorldTarget = (magic, spell) -> {
                aiming = magic;
                aimedSpell = spell;
                log(spell == SpellCatalog.AWAKEN ? "Awaken — choose a character on the map, Esc to cancel."
                        : SpellCatalog.NAMES[spell] + " — choose a target, I for inventory, Esc to cancel.");
            };
            spellbook.open(stage, initial);
        } catch (IOException ex) {
            log("Unable to load spellbook artwork.");
        }
    }

    private void openInventory() {
        openInventory(null);
    }

    private void openInventory(ObjectEntry container) {
        if (container != null && !canAccessContainer(container)) {
            log("That container is out of reach.");
            return;
        }
        if (container != null && inventory.locked(container) && !usecodeWorld.unlock(container)) {
            log(container.shapeIndex == 522 ? "Chest is locked." : "That container is sealed.");
            return;
        }
        cancelDrag();
        peek.dismiss();
        movement.clearInput();
        movementCursor.reset();
        useKeyHeld = false;
        clicks.reset();
        characterName.setVisible(false);
        try {
            inventoryDialog = new InventoryDialog(game, Ultima7.SKIN, usecodeWorld.partyMembers(), itemNames, new InventoryDialog.WorldActions() {
                @Override
                public String activate(Inventory source, ObjectEntry item, ItemInteraction.Action action) {
                    return activateItem(source, item, action);
                }

                @Override
                public boolean targeting() {
                    return GameScreen.this.targeting();
                }

                @Override
                public boolean hasScript(ObjectEntry item) {
                    return scripts.hasItemScript(item);
                }

                @Override
                public void target(ObjectEntry item) {
                    dismissInventory();
                    selectTarget(ItemInteraction.target(item));
                }

                @Override
                public String dropNear(Inventory source, ObjectEntry item) {
                    return source.dropNear(item, collision, avatar);
                }

                @Override
                public String dropAt(Inventory source, ObjectEntry item, float x, float y) {
                    return dropAtMapPoint(source, item, x, y, false);
                }

                @Override
                public void preview(ObjectEntry item, float x, float y) {
                    GameData.Frame sprite = game.records.get(item.shapeIndex).frame(inventory.iconFrame(item));
                    if (sprite == null || sprite.texture == null) {
                        return;
                    }
                    dragPreview.setDrawable(new TextureRegionDrawable(sprite.texture));
                    dragPreview.setSize(sprite.width * unitScale, sprite.height * unitScale);
                    dragPreview.setPosition(x - dragPreview.getWidth() / 2, y - dragPreview.getHeight() / 2);
                    dragPreview.setVisible(true);
                    dragPreview.toFront();
                }

                @Override
                public void cancelPreview() {
                    dragPreview.setVisible(false);
                }
            }, () -> {
                usecodeWorld.gumps = null;
                inventoryDialog = null;
            }, container);
            usecodeWorld.gumps = inventoryDialog;
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load the original inventory gump", exception);
        }
        inventoryDialog.open(stage);
    }

    private String dropAtMapPoint(Inventory source, ObjectEntry item, float uiX, float uiY, boolean fromMap) {
        if (uiX < MAP_SCREEN_X || uiX >= MAP_SCREEN_X + MAP_VIEWPORT_DIM
                || uiY < MAP_SCREEN_Y || uiY >= MAP_SCREEN_Y + MAP_VIEWPORT_DIM) {
            return "Cannot drop that here.";
        }
        Vector2 screen = stage.stageToScreenCoordinates(new Vector2(uiX, uiY));
        Vector2 point = mapViewPort.unproject(screen);
        float worldX = point.x / unitScale, worldY = MAP_TILE_HEIGHT * TILE_DIM - point.y / unitScale;
        ObjectEntry target = renderer.pickObject(worldX, worldY);
        String message = scripts.useOnDrop(item, target);
        if (message != null) {
            return message;
        }
        if (target != null && target.npc != null) {
            for (ObjectEntry member : usecodeWorld.partyMembers()) {
                if (member == target) {
                    return usecodeWorld.inventoryFor(member).store(item, member);
                }
            }
            return "Cannot give items to that character.";
        }
        if (target != null && target.shapeIndex == Shapes.CRATE && item.shapeIndex == Shapes.CRATE) {
            return source.stackCrate(item, target, collision);
        }
        if (inventory.container(target)) {
            if (!canAccessContainer(target)) {
                return "That container is out of reach.";
            }
            return inventory.store(item, target);
        }
        int lift = movement.getLift();
        int projectionLift = lift;
        if (fromMap && target != null) {
            if (target.npc != null) {
                return "Cannot drop that here.";
            }
            GameData.ShapeRecord shape = game.records.get(target.shapeIndex);
            if (shape.isSolid()) {
                projectionLift = target.tz + shape.get3dHeight();
                if (projectionLift > lift + 4) {
                    return "That spot is too high.";
                }
            }
        }
        int x = (int) Math.floor((worldX + projectionLift * TILE_DIM / 2f) / TILE_DIM);
        int y = (int) Math.floor((worldY + projectionLift * TILE_DIM / 2f) / TILE_DIM);
        return fromMap ? source.moveOnMap(item, collision, x, y, lift) : source.drop(item, collision, x, y, lift);
    }

    private void dismissInventory() {
        if (inventoryDialog != null) {
            inventoryDialog.dismiss();
        }
    }

    private void openClothMap() {
        if (clothMap != null) {
            return;
        }
        movement.clearInput();
        movementCursor.reset();
        try {
            clothMap = new ClothMapView(game.staticDir.resolve("SPRITES.VGA"), Ultima7.SKIN,
                    game.dayPalette(), movement.getX(), movement.getY(),
                    usecodeWorld.hasPartyItem(650) && !renderer.isObserverInside());
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load the original cloth map", exception);
        }
        clothMap.fit(viewport.getWorldWidth(), viewport.getWorldHeight());
        stage.addActor(clothMap);
    }

    private void dismissClothMap() {
        if (clothMap == null) {
            return;
        }
        clothMap.dispose();
        clothMap = null;
    }

    private boolean canAccessContainer(ObjectEntry container) {
        return usecodeWorld.canAccessContainer(container, collision);
    }

    private String activateItem(Inventory source, ObjectEntry item, ItemInteraction.Action action) {
        boolean carried = source.carried(item);
        switch (action) {
            case SPELLBOOK:
                openSpellbook(item);
                break;
            case FOOD:
                if (!carried && !collision.canReach(avatar, item)) {
                    return "Move closer to " + itemNames.name(item) + ".";
                }
                openPartyChoice(item);
                break;
            case TORCH:
                return carried ? scripts.partyTorch.use(item) : scripts.useTorch(source, item);
            case MAP:
                openClothMap();
                break;
            case UNLOCK:
                if (!usecodeWorld.unlock(item)) {
                    return item.shapeIndex == 522 ? "Chest is locked." : "That container is sealed.";
                }
                break;
            case CONTAINER:
                openInventory(item);
                break;
            case WINCH:
                return portcullises.activate(item, movement.getX(), movement.getY(), movement.getLift(), movement.getHeight()).message;
            case SWITCH:
                if (!scripts.activateWallControl(item)) {
                    return "Move closer to the switch or lever.";
                }
                break;
            case DOOR:
                if (!collision.canReachControl(avatar, item)) {
                    return "Move closer to the door.";
                }
                return doors.toggle(item, movement.getX(), movement.getY(), movement.getLift(), movement.getHeight()).message;
            case READ:
            case SCRIPT:
            case BED:
                if (!scripts.hasItemScript(item)) {
                    return "No use action for " + itemNames.name(item) + ".";
                }
                if (!carried && action == ItemInteraction.Action.SCRIPT && item.shapeIndex != 292
                        && item.shapeIndex != 873 && !collision.canReach(avatar, item)
                        && !(BargeSystem.control(item.shapeIndex) && usecodeWorld.barges.under(item) != null
                        && usecodeWorld.barges.under(item) == usecodeWorld.barges.under(avatar))) {
                    return "Move closer to " + itemNames.name(item) + ".";
                }
                Usecode.Session session = scripts.interact(item);
                // Books and signs sometimes start with a short spoken message.
                for (int n = 0; n < 32 && session.waiting() == Usecode.Wait.TEXT; n++) {
                    session.advance();
                }
                if (session.waiting() == Usecode.Wait.ERROR) {
                    return session.error();
                }
                if (session.mapRequested()) {
                    openClothMap();
                } else if (session.waiting() == Usecode.Wait.BOOK || session.waiting() == Usecode.Wait.SIGN) {
                    readingSession = session;
                    showReadingSession();
                } else if (session.waiting() != Usecode.Wait.DONE || !session.transcript().isEmpty()) {
                    dismissInventory();
                    presentScript(item, session);
                }
                break;
            default:
                return "Nothing happens.";
        }
        return null;
    }

    private void showReadingSession() {
        movementCursor.reset();
        characterName.setVisible(false);
        try {
            if (readingSession.waiting() == Usecode.Wait.SIGN) {
                sign = new SignView(game.dayPalette(), game.staticDir.resolve("GUMPS.VGA"), Ultima7.SKIN, readingSession.sign(), this::dismissReading);
                sign.fit(viewport.getWorldWidth(), viewport.getWorldHeight());
                stage.addActor(sign);
                return;
            }
            reading = new ReadingView(game.dayPalette(), game.staticDir.resolve("GUMPS.VGA"), Ultima7.SKIN,
                    readingSession.isScroll(), readingSession.bookText(), this::dismissReading);
        } catch (IOException exception) {
            readingSession = null;
            throw new IllegalStateException("Unable to load the original reading gump", exception);
        }
        reading.fit(viewport.getWorldWidth(), viewport.getWorldHeight());
        stage.addActor(reading);
    }

    private void dismissReading() {
        if (reading == null && sign == null) {
            return;
        }
        if (reading != null) {
            reading.dispose();
            reading = null;
        }
        if (sign != null) {
            sign.dispose();
            sign = null;
        }
        if (readingSession != null && readingSession == conversation.reading()) {
            readingSession = null;
            conversation.finishReading();
            return;
        }
        if (readingSession != null) {
            readingSession.advance();
        }
        if (readingSession != null && !worldSuspended
                && (readingSession.waiting() == Usecode.Wait.SIGN || readingSession.waiting() == Usecode.Wait.BOOK)) {
            showReadingSession();
            return;
        }
        if (readingSession != null && readingSession.waiting() == Usecode.Wait.ERROR) {
            log(readingSession.error());
        }
        readingSession = null;
    }

    private void cancelDrag() {
        dragCandidate = null;
        dragging = false;
        dragPointer = -1;
        dragPreview.setVisible(false);
        renderer.setDraggedObject(null);
    }

    private void updateMousePosition(int screenX, int screenY) {
        mouseUi.set(screenX, screenY);
        viewport.unproject(mouseUi);
        mouseInMap = saves == null && usecodeWorld.cameraActor == null && !conversation.choosingBook()
                && spellbook == null && partyChoice == null && stats == null && (targeting() || !scriptControlsAvatar())
                && goTo == null && inventoryDialog == null && clothMap == null && reading == null && sign == null
                && !peek.isVisible() && mouseUi.x >= MAP_SCREEN_X && mouseUi.x < MAP_SCREEN_X + MAP_VIEWPORT_DIM
                && mouseUi.y >= MAP_SCREEN_Y && mouseUi.y < MAP_SCREEN_Y + MAP_VIEWPORT_DIM
                && !(shipButton.isVisible() && shipButton.hit(mouseUi.x - shipButton.getX(), mouseUi.y - shipButton.getY(), true) != null);
    }

    private ObjectEntry objectAt(int screenX, int screenY) {
        updateMousePosition(screenX, screenY);
        if (!mouseInMap) {
            return null;
        }
        mouseWorld.set(screenX, screenY);
        mapViewPort.unproject(mouseWorld);
        return renderer.pickObject(mouseWorld.x / unitScale,
                MAP_TILE_HEIGHT * TILE_DIM - mouseWorld.y / unitScale);
    }

    private boolean canStartDrag(ObjectEntry item) {
        return item != null && !UsecodeWorld.isFountain(item) && !PortcullisInteraction.isWinch(item.shapeIndex)
                && !UsecodeScheduler.isWallControl(item) && inventory.canGrab(item, collision);
    }

    private void updateMapHover(int screenX, int screenY) {
        ObjectEntry hovered = objectAt(screenX, screenY);
        boolean showCursor = mouseInMap && !conversation.isOpen() && dragCandidate == null && saveRequest == 0;
        boolean canGrab = showCursor && !tactics.active && canStartDrag(hovered);
        movementCursor.show(showCursor, canGrab);
        boolean targeting = targeting() && mouseInMap;
        characterName.setVisible(targeting || hovered != null && !dragging);
        if (!characterName.isVisible()) {
            return;
        }
        if (targeting) {
            ObjectEntry source = conversation.targetSource();
            String prompt = aiming != null ? SpellCatalog.NAMES[aimedSpell] : source == null || source.npc != null ? "Target" : "Use " + itemNames.name(source) + " on";
            characterName.setText(prompt + " " + (hovered == null ? "..." : itemNames.name(hovered)));
        } else {
            characterName.setText(itemNames.name(hovered));
        }
        characterName.pack();
        characterName.setPosition(Math.min(mouseUi.x + 14, MAP_SCREEN_X + MAP_VIEWPORT_DIM - characterName.getWidth()),
                Math.min(mouseUi.y + 18, MAP_SCREEN_Y + MAP_VIEWPORT_DIM - characterName.getHeight()));
    }

    @Override
    public boolean mouseMoved(int screenX, int screenY) {
        if (conversation.choosingBook()) {
            return false;
        }
        updateMousePosition(screenX, screenY);
        return mouseInMap;
    }

    @Override
    public boolean touchDown(int screenX, int screenY, int pointer, int button) {
        if (peek.viewingCrystalBall()) {
            peek.dismiss();
            clicks.reset();
            return true;
        }
        if (conversation.choosingBook()) {
            return false;
        }
        if (reading != null || sign != null) {
            return false;
        }
        if (clothMap != null) {
            dismissClothMap();
            return true;
        }
        if (targeting()) {
            if (button == Buttons.RIGHT) {
                dismissInventory();
                selectTarget(0);
                return true;
            }
            if (inventoryDialog != null) {
                return false;
            }
            ObjectEntry target = objectAt(screenX, screenY);
            if (!mouseInMap || button != Buttons.LEFT) {
                return false;
            }
            if (target != null) {
                selectTarget(ItemInteraction.target(target));
            } else {
                float tile = TILE_DIM * unitScale;
                int x = (int) Math.floor(mouseWorld.x / tile);
                int y = (int) Math.floor(MAP_TILE_HEIGHT - mouseWorld.y / tile);
                if (x >= 0 && x < GameData.MAP_TILE_WIDTH && y >= 0 && y < GameData.MAP_TILE_HEIGHT) {
                    selectTarget(ItemInteraction.tile(x, y, 0));
                }
            }
            return true;
        }
        if (scriptControlsAvatar() && !conversation.isOpen()) {
            return false; // Allow the stage to receive volume slider input.
        }
        if (partyChoice != null && button == Buttons.RIGHT) {
            cancelChoice();
            return true;
        }
        if (spellbook != null || partyChoice != null || stats != null || goTo != null || inventoryDialog != null) {
            return false;
        }
        if (peek.isVisible()) {
            return true;
        }
        updateMousePosition(screenX, screenY);
        if (conversation.isOpen()) {
            return mouseInMap;
        }
        ObjectEntry clicked = button == Buttons.LEFT && mouseInMap ? objectAt(screenX, screenY) : null;
        boolean combatClick = clicked != null && clicked.npc != null
                && (tactics.active || tactics.paused() || tactics.enemy(avatar, clicked));
        if (mouseInMap && !interfacePaused() && (combatClick || button == Buttons.RIGHT)) {
            if (button == Buttons.LEFT && clicked != null && clicked.npc != null) {
                tactics.select(clicked);
            } else if (button == Buttons.RIGHT) {
                mouseWorld.set(screenX, screenY);
                mapViewPort.unproject(mouseWorld);
                float tile = TILE_DIM * unitScale;
                float lift = tactics.member.tz / 2f;
                tactics.move((int) Math.floor(mouseWorld.x / tile + lift),
                        (int) Math.floor(MAP_TILE_HEIGHT - mouseWorld.y / tile + lift));
            }
            return true;
        }
        if (!tactics.active && clicked != null) {
            tactics.cancel(avatar);
        }
        if (clicked != null && clicked.npc != null && clicked.npc.id != 0) {
            if (usecodeWorld.isDead(clicked) || usecodeWorld.asleep(clicked)) {
                log(itemNames.name(clicked) + (usecodeWorld.isDead(clicked) ? " is dead." : " is asleep."));
                return true;
            }
            cancelDrag();
            movement.clearInput();
            useKeyHeld = false;
            clicks.reset();
            movementCursor.reset();
            characterName.setVisible(false);
            conversation.start(clicked);
            return true;
        }
        if (button == Buttons.LEFT && mouseInMap) {
            if (clicks.twice(clicked, renderer, mouseUi.x, mouseUi.y)) {
                cancelDrag();
                movement.clearInput();
                String message = activateItem(inventory, clicked, ItemInteraction.action(inventory, clicked, false, false));
                if (message != null) {
                    log(message);
                }
                return true;
            }
            if (canStartDrag(clicked)) {
                dragCandidate = clicked;
                dragPointer = pointer;
                dragStartX = mouseUi.x;
                dragStartY = mouseUi.y;
                movement.clearInput();
                movementCursor.reset();
                return true;
            }
            if (clicked != null && clicked.npc == null) {
                log(itemNames.name(clicked));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean touchDragged(int screenX, int screenY, int pointer) {
        if (reading != null || sign != null) {
            return false;
        }
        if (clothMap != null) {
            return true;
        }
        updateMousePosition(screenX, screenY);
        if (dragCandidate != null && pointer == dragPointer) {
            float dx = mouseUi.x - dragStartX, dy = mouseUi.y - dragStartY;
            if (!dragging && dx * dx + dy * dy > 16) {
                GameData.Frame sprite = game.records.get(dragCandidate.shapeIndex).frame(inventory.iconFrame(dragCandidate));
                if (sprite == null || sprite.texture == null) {
                    cancelDrag();
                    return true;
                }
                dragging = true;
                clicks.reset();
                renderer.setDraggedObject(dragCandidate);
                dragPreview.setDrawable(new TextureRegionDrawable(sprite.texture));
                dragPreview.setSize(sprite.width * unitScale, sprite.height * unitScale);
                dragPreview.setVisible(true);
                characterName.setVisible(false);
            }
            dragPreview.setPosition(mouseUi.x - dragPreview.getWidth() / 2, mouseUi.y - dragPreview.getHeight() / 2);
            return true;
        }
        return false;
    }

    @Override
    public boolean touchUp(int screenX, int screenY, int pointer, int button) {
        if (reading != null || sign != null) {
            return false;
        }
        updateMousePosition(screenX, screenY);
        if (dragCandidate != null && pointer == dragPointer && button == Buttons.LEFT) {
            if (dragging && mouseInMap && inventory.canGrab(dragCandidate, collision)) {
                String error = dropAtMapPoint(inventory, dragCandidate, mouseUi.x, mouseUi.y, true);
                if (error != null) {
                    log(error);
                }
            }
            if (!dragging && mouseInMap && objectAt(screenX, screenY) == dragCandidate) {
                log(itemNames.name(dragCandidate));
            }
            cancelDrag();
            return true;
        }
        return false;
    }

    private void finishTurn(int currentX, int currentY) {
        Moongates.Destination destination = moongates.step(movement);
        if (destination != null) {
            tactics.reset();
            updateMapPixelCoords();
            movementCursor.reset();
            clicks.reset();
            log("Moongate to " + destination.name + ".");
        }
    }

    private void log(String s) {
        conversation.announce(null, s);
    }

    @Override
    public boolean scrolled(float amountX, float amountY) {
        if (reading != null || sign != null) {
            return true;
        }
        return clothMap != null;
    }

    @Override
    public boolean touchCancelled(int screenX, int screenY, int pointer, int button) {
        if (dragCandidate != null && pointer == dragPointer) {
            cancelDrag();
            return true;
        }
        return false;
    }

    @Override
    public void dispose() {
        npcSimulation.close();
        if (saves != null) {
            saves.dispose();
        }
        suspendWorld();
        conversation.dispose();
        spellSprites.dispose();
        peek.dispose();
        movementCursor.dispose();
        ambience.close();
        combatSounds.close();
        guardianSpeech.close();
        renderer.dispose();
        batch.dispose();
        stage.dispose();
    }

    private void openPartyChoice(ObjectEntry item) {
        movement.clearInput();
        movementCursor.reset();
        characterName.setVisible(false);
        useKeyHeld = false;
        boolean food = UsecodeWorld.isFood(item);
        partyChoice = new PartyChoiceDialog(Ultima7.SKIN, usecodeWorld, item, member -> {
            partyChoice.hide(null);
            partyChoice = null;
            String result = member == null ? "Cancelled." : food
                    ? usecodeWorld.feed(item, member) : usecodeWorld.useFountain(item, member);
            if (inventoryDialog != null) {
                inventoryDialog.foodResult(result);
            } else {
                log(result);
            }
        });
        partyChoice.show(stage, null);
        partyChoice.centerOn(stage);
    }

    private void cancelChoice() {
        partyChoice.choose.accept(null);
    }

    static final class PartyChoiceDialog extends Dialog {

        private final java.util.function.Consumer<ObjectEntry> choose;

        PartyChoiceDialog(Skin skin, UsecodeWorld world, ObjectEntry item,
                java.util.function.Consumer<ObjectEntry> choose) {
            super("", skin, "dialog");
            this.choose = choose;
            boolean food = UsecodeWorld.isFood(item);
            String prefix = food ? "food-" : "fountain-";
            setName(prefix + "dialog");
            setModal(true);
            setMovable(false);
            getTitleTable().setVisible(false);
            setBackground(skin.newDrawable("white", new Color(0x302e2bff)));
            pad(22);
            Table body = getContentTable();
            body.add(new Label(item.shapeIndex == 377 ? "Who will eat?" : "Who will drink?", skin, "default-24")).padBottom(14).row();
            for (ObjectEntry member : world.partyMembers()) {
                String name = member.npc.id == 0 ? "Avatar" : UsecodeWorld.name(member);
                int[] stats = world.actorProperties(member);
                if (food) {
                    name += "  -  " + UsecodeWorld.hunger(stats[9]) + " (" + stats[9] + "/31)";
                }
                TextButton button = option(skin, name, prefix + "member-" + member.npc.id, member);
                button.setDisabled(world.isDead(member) || food && (world.cannotAct(member, false) || stats[3] <= 0));
                body.add(button).minWidth(280).growX().height(38).padBottom(6).row();
            }
            body.add(option(skin, "Cancel", prefix + "cancel", null)).width(140).height(36).padTop(8);
        }

        private TextButton option(Skin skin, String text, String name, ObjectEntry member) {
            TextButton button = new TextButton(text, skin);
            button.setName(name);
            button.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    choose.accept(member);
                }
            });
            return button;
        }

        void centerOn(Stage stage) {
            setPosition(Math.round((stage.getWidth() - getWidth()) / 2),
                    Math.round((stage.getHeight() - getHeight()) / 2));
        }
    }

    private void showImpact(CombatSystem.Impact hit) {
        if (!tactics.ally(hit.actor) && !tactics.ally(hit.target)) {
            return;
        }
        int slot = nextImpact++ % impacts.length;
        Label label = impacts[slot];
        label.setText(" " + hit.text + " ");
        label.setColor(hit.damage == 0 ? Color.LIGHT_GRAY : tactics.ally(hit.target) ? Color.SALMON : Color.GOLD);
        label.pack();
        impactTargets[slot] = hit.target;
        impactTimes[slot] = npcSimulation.elapsedSeconds();
        String from = hit.actor == avatar ? "Avatar" : itemNames.name(hit.actor);
        String to = hit.target == avatar ? "Avatar" : UsecodeWorld.name(hit.target);
        log(from + " vs " + to + "   " + hit.text);
    }

    private void drawImpacts() {
        for (int i = 0; i < impacts.length; i++) {
            ObjectEntry actor = impactTargets[i];
            if (actor == null) {
                continue;
            }
            double age = npcSimulation.elapsedSeconds() - impactTimes[i];
            Label label = impacts[i];
            label.setVisible(false);
            if (age >= .9 || actor.currentChunk == null) {
                impactTargets[i] = null;
                continue;
            }
            if (interfacePaused() || !markerAt(ActorMotion.x(actor), ActorMotion.y(actor), actor.tz)) {
                continue;
            }
            float left = Math.max(MAP_SCREEN_X, Math.min(marker.x - label.getWidth() / 2,
                    MAP_SCREEN_X + MAP_VIEWPORT_DIM - label.getWidth()));
            label.setPosition(left, Math.min(marker.y + 32 + (float) age * 38, MAP_SCREEN_Y + MAP_VIEWPORT_DIM - 36 - label.getHeight()));
            label.setVisible(true);
        }
    }

    private void drawProjectiles() {
        float tile = TILE_DIM * unitScale;
        for (Projectile p : npcSimulation.combat.projectiles) {
            float x = POINTER_X - mapPixelCoords.x + (p.x + .5f - p.z / 2) * tile;
            float y = POINTER_Y - mapPixelCoords.y + (MAP_TILE_HEIGHT - p.y - .5f + p.z / 2) * tile;
            int sprite = p.shot.sprite;
            GameData.ShapeRecord shape = sprite >= 0 && sprite < game.records.size() ? game.records.get(sprite) : null;
            GameData.Frame f = shape != null && shape.frames != null && shape.frames.length >= 24
                    ? shape.frames[p.frame()] : null;
            float w = f == null ? 5 : f.width * unitScale, h = f == null ? 5 : f.height * unitScale;
            float left = x - w / 2, bottom = y - h / 2;
            if (left < MAP_SCREEN_X || bottom < MAP_SCREEN_Y || left + w > MAP_SCREEN_X + MAP_VIEWPORT_DIM
                    || bottom + h > MAP_SCREEN_Y + MAP_VIEWPORT_DIM) {
                continue;
            }
            if (f != null && f.texture != null) {
                batch.draw(f.texture, left, bottom, w, h);
            } else {
                batch.setColor(Color.GOLD);
                batch.draw(game.whitePixel(), x - 2, y - 2, 5, 5);
                batch.setColor(Color.WHITE);
            }
        }
    }

    private void drawCombat() {
        float saved = batch.getPackedColor();
        drawImpacts();
        batch.setPackedColor(saved);
        boolean dead = usecodeWorld.isDead(avatar);
        String status = avatarStatus.update();
        combatPanel.setVisible(dead ? saves == null : !interfacePaused() && (tactics.active || tactics.paused() || !status.isEmpty()));
        if (combatPanel.isVisible()) {
            String mode = dead ? "The Avatar has fallen    F3 Load game    F9 Quickload"
                    : tactics.paused() ? "PAUSED   ·   Space to resume" : tactics.active ? "COMBAT" : "";
            combatMode.setText(mode.isEmpty() ? status : status.isEmpty() ? mode : mode + "\n" + status);
            combatMode.setColor(dead || !status.isEmpty() ? Color.SALMON : tactics.paused() ? Color.GOLD : Color.WHITE);
            combatPanel.pack();
            combatPanel.setPosition(MAP_SCREEN_X + (MAP_VIEWPORT_DIM - combatPanel.getWidth()) / 2,
                    MAP_SCREEN_Y + MAP_VIEWPORT_DIM - combatPanel.getHeight() - 6);
        }
        if (dead || interfacePaused()) {
            return;
        }
        drawProjectiles();
        for (CombatControls.Order order : tactics.orders()) {
            if (order.magic != null) {
                continue;
            }
            if (order.target == null && markerAt(order.x, order.y, order.z, 7)) {
                batch.setColor(tactics.active ? Color.CYAN : WALK_MARKER);
                batch.draw(game.whitePixel(), marker.x - 7, marker.y - 1, 14, 2);
                batch.draw(game.whitePixel(), marker.x - 1, marker.y - 7, 2, 14);
            }
        }
        if (tactics.active) {
            for (ObjectEntry actor : renderer.visibleObjects()) {
                if (actor.npc == null) {
                    continue;
                }
                if (tactics.ally(actor)) {
                    markActor(actor, Color.CYAN);
                } else if (tactics.enemy(avatar, actor)) {
                    markActor(actor, Color.SALMON);
                }
            }
        }
        batch.setPackedColor(saved);
    }

    private boolean markerAt(int x, int y, int z) {
        return markerAt(x, y, z, 18);
    }

    private boolean markerAt(int x, int y, int z, int margin) {
        tileToWorld(marker, x, y, z, unitScale);
        marker.x += POINTER_X - mapPixelCoords.x + TILE_DIM * unitScale / 2;
        marker.y += POINTER_Y - mapPixelCoords.y + TILE_DIM * unitScale / 2;
        return marker.x >= MAP_SCREEN_X + margin && marker.x < MAP_SCREEN_X + MAP_VIEWPORT_DIM - margin
                && marker.y >= MAP_SCREEN_Y + margin && marker.y < MAP_SCREEN_Y + MAP_VIEWPORT_DIM - margin;
    }

    private void markActor(ObjectEntry actor, Color color) {
        if (actor == null || !usecodeWorld.hasCombatant(actor) || actor.hidden
                || !markerAt(ActorMotion.x(actor), ActorMotion.y(actor), actor.tz)) {
            return;
        }
        int[] stats = usecodeWorld.actorProperties(actor);
        float hp = Math.max(0, Math.min(1, (float) stats[3] / Math.max(1, stats[0])));
        batch.setColor(Color.BLACK);
        batch.draw(game.whitePixel(), marker.x - 17, marker.y - 15, 34, 6);
        batch.setColor(hp <= .25f && tactics.ally(actor) ? Color.RED : color);
        batch.draw(game.whitePixel(), marker.x - 16, marker.y - 14, 32 * hp, 4);
    }

    private boolean worldPaused() {
        return tactics.paused() || interfacePaused() || usecodeWorld.isDead(avatar);
    }

    private boolean interfacePaused() {
        return aiming != null || spellbook != null || stats != null || partyChoice != null || saves != null || saveRequest != 0 || worldSuspended || goTo != null || inventoryDialog != null || clothMap != null || reading != null || sign != null || dragCandidate != null
                || peek.isVisible() || conversation.isOpen();
    }

    public class AvatarMovementTimer implements Runnable {

        @Override
        public void run() {
            if (!worldPaused() && !scriptControlsAvatar() && tactics.stepAvatar()) {
                updateMapPixelCoords();
                finishTurn(movement.getX(), movement.getY());
            }
        }
    }

    private boolean recoveryLoad(int key) {
        return (key == Keys.F3 || key == Keys.F9) && (usecodeWorld.health(avatar) <= 0
                || canUseShortcut(key) && usecodeWorld.cannotAct(avatar, false));
    }

    private void requestSave(int key) {
        boolean recovery = recoveryLoad(key);
        if (interfacePaused() || !recovery && (worldPaused() || scriptControlsAvatar() || game.flags[0x3b] == 0 || portcullises.moving())) {
            log("Save and load are available during normal play.");
            return;
        }
        movement.clearInput();
        movementCursor.reset();
        saveRequest = key;
    }

    private void handleSaveRequest() {
        int key = saveRequest;
        saveRequest = 0;
        if (interfacePaused() || worldPaused() && !recoveryLoad(key)) {
            return;
        }
        try {
            if (key == Keys.F9) {
                loader.open(SaveGame.slot(0));
                return;
            }
            if (recoveryLoad(key)) {
                saves = new SaveGameDialog(stage, Ultima7.SKIN, loader, () -> saves = null);
                return;
            }
            byte[] picture = SaveGameDialog.screenshot(renderer);
            SaveGameDialog.Save writer = (path, name) -> {
                SaveGame.capture(game, usecodeWorld, npcSimulation, scripts, name, picture).write(path);
                log("Saved " + name);
            };
            if (key == Keys.F5) {
                writer.write(SaveGame.slot(0), "Quick Save");
            } else {
                saves = new SaveGameDialog(stage, Ultima7.SKIN, loader, writer, picture, key == Keys.F2, () -> saves = null);
            }
        } catch (Exception e) {
            Gdx.app.error("Saved games", "Operation failed", e);
            log(key == Keys.F9 ? "No readable quick save." : "Could not save game.");
        }
    }

    private final class DiskIcon extends com.badlogic.gdx.scenes.scene2d.utils.BaseDrawable {

        DiskIcon() {
            setMinWidth(32);
            setMinHeight(32);
        }

        @Override
        public void draw(Batch batch, float x, float y, float width, float height) {
            float old = batch.getPackedColor();
            float u = width / 16, v = height / 16;
            batch.setColor(.13f, .15f, .19f, 1);
            batch.draw(game.whitePixel(), x + u, y + v, 14 * u, 13 * v);
            batch.draw(game.whitePixel(), x + u, y + 14 * v, 12 * u, v);
            batch.setColor(.96f, .82f, .49f, 1);
            batch.draw(game.whitePixel(), x + 3 * u, y + 2 * v, 10 * u, 6 * v);
            batch.setColor(.8f, .85f, .88f, 1);
            batch.draw(game.whitePixel(), x + 4 * u, y + 10 * v, 8 * u, 5 * v);
            batch.setColor(.2f, .22f, .25f, 1);
            batch.draw(game.whitePixel(), x + 9 * u, y + 11 * v, 2 * u, 3 * v);
            batch.draw(game.whitePixel(), x + 5 * u, y + 5 * v, 6 * u, v);
            batch.setPackedColor(old);
        }
    }

}
