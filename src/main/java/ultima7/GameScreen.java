package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.Input.Buttons;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.Vector2;
import java.nio.file.Paths;
import java.nio.file.Files;
import java.io.IOException;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.scenes.scene2d.actions.Actions;
import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.badlogic.gdx.utils.viewport.Viewport;
import ultima7.Constants.Direction;
import ultima7.Constants.ObjectEntry;
import static ultima7.Constants.MAP_TILE_HEIGHT;
import static ultima7.Constants.TILE_DIM;
import static ultima7.Ultima7.MAP_VIEWPORT_DIM;

public class GameScreen extends BaseScreen {

    private final U7MapRenderer renderer;
    private final Batch batch;
    private final GameFrame frame = new GameFrame();
    private final Label locationLabel = new Label("", Ultima7.SKIN, "hud");
    private final Label characterName = new Label("", Ultima7.SKIN, "hud");
    private final ConversationPanel conversation;
    private final Viewport mapViewPort;
    private final Stage mapStage;

    private final float unitScale = 2.0f;

    Texture debugGridTexture = Constants.getTexture(Color.YELLOW, 1, 1);

    private static final int MAP_SCREEN_X = 32;
    private static final int MAP_SCREEN_Y = 80;
    private static final int POINTER_X = TILE_DIM * 52;
    private static final int POINTER_Y = TILE_DIM * 56;
    private final PlayerMovement movement;
    private final MovementCursor movementCursor;
    private final DoorInteraction doors;
    private final PortcullisInteraction portcullises;
    private final Moongates moongates;
    private final AreaPeek peek = new AreaPeek(Constants.REGIONS, MAP_VIEWPORT_DIM, unitScale);
    private final Vector2 mouseUi = new Vector2();
    private final Vector2 mouseWorld = new Vector2();
    private ObjectEntry lastClickedWinch;
    private float lastWinchClickTime;
    private float lastWinchClickX;
    private float lastWinchClickY;
    private boolean mouseInMap;
    private boolean useKeyHeld;
    private boolean goToKeyHeld;
    private GoToDialog goTo;
    private String status = "";
    private float statusUntil;

    public GameScreen() {
        WorldCollision collision = new WorldCollision(Constants.REGIONS, Constants.RECORDS);
        ObjectEntry avatar = findAvatar();
        int avatarHeight = Constants.RECORDS.get(avatar.shapeIndex).get3dHeight();
        movement = new PlayerMovement(collision, Math.max(1, avatarHeight), avatar);
        doors = new DoorInteraction(collision);
        portcullises = new PortcullisInteraction(collision);
        try {
            moongates = new Moongates(Constants.REGIONS, collision,
                    Files.readAllBytes(Paths.get(Constants.GAMEDATDIR, "FLAGINIT")));
            movementCursor = new MovementCursor(Paths.get(Constants.STATICDIR, "POINTERS.SHP"),
                    Constants.palettes.get(Constants.PALETTE_DAY));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load walking cursors or moongate state", exception);
        }
        batch = new SpriteBatch();

        stage = new Stage(viewport);
        locationLabel.setName("location-status");
        locationLabel.setAlignment(Align.left);
        locationLabel.setTouchable(Touchable.disabled);
        stage.addActor(locationLabel);
        try {
            conversation = new ConversationPanel(Ultima7.SKIN, stage, Paths.get(Constants.STATICDIR),
                    Files.readAllBytes(Paths.get(Constants.GAMEDATDIR, "FLAGINIT")), new ConversationWorld(Constants.REGIONS));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load original conversations", exception);
        }
        stage.addActor(conversation);
        characterName.setName("character-hover-name");
        characterName.setTouchable(Touchable.disabled);
        Label.LabelStyle hoverStyle = new Label.LabelStyle(characterName.getStyle());
        hoverStyle.background = Ultima7.SKIN.newDrawable("default-round", new Color(0xfcf5bdff));
        characterName.setStyle(hoverStyle);
        characterName.setVisible(false);
        stage.addActor(characterName);

        camera = new OrthographicCamera(Ultima7.MAP_VIEWPORT_DIM, Ultima7.MAP_VIEWPORT_DIM);

        mapViewPort = new ScreenViewport(camera);

        mapStage = new Stage(mapViewPort);

        renderer = new U7MapRenderer(Constants.REGIONS, unitScale);

        SequenceAction seq1 = Actions.action(SequenceAction.class);
        seq1.addAction(Actions.delay(5f));
        seq1.addAction(Actions.run(new GameTimer()));
        stage.addAction(Actions.forever(seq1));

        SequenceAction seq2 = Actions.action(SequenceAction.class);
        seq2.addAction(Actions.delay(.1f));
        seq2.addAction(Actions.run(new AvatarMovementTimer()));
        stage.addAction(Actions.forever(seq2));

        setMapPixelCoords(this.newMapPixelCoords, 1079, 2214);

    }

    private static ObjectEntry findAvatar() {
        for (Constants.Region[] row : Constants.REGIONS) {
            for (Constants.Region region : row) {
                if (region == null) {
                    continue;
                }
                for (Constants.Chunk[] chunks : region.chunks) {
                    for (Constants.Chunk chunk : chunks) {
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
        Gdx.input.setInputProcessor(new InputMultiplexer(this, stage));
    }

    @Override
    public void hide() {
        conversation.close();
        dismissGoTo();
        goToKeyHeld = false;
        peek.dismiss();
        movement.clearInput();
        useKeyHeld = false;
        lastClickedWinch = null;
        movementCursor.reset();
    }

    @Override
    public void pause() {
        conversation.close();
        dismissGoTo();
        goToKeyHeld = false;
        peek.dismiss();
        movement.clearInput();
        useKeyHeld = false;
        lastClickedWinch = null;
        movementCursor.reset();
    }

    @Override
    public void setMapPixelCoords(Vector3 v, int tilex, int tiley) {
        if (v == newMapPixelCoords) {
            movement.setPosition(tilex, tiley, 0);
            moongates.arrived(tilex, tiley, 0);
        }
        tileToWorld(v, tilex, tiley, 0, unitScale);
    }

    static void tileToWorld(Vector3 target, int x, int y, int lift, float scale) {
        float liftPixels = lift * TILE_DIM * scale / 2;
        target.set(x * TILE_DIM * scale - liftPixels,
                (MAP_TILE_HEIGHT - y - 1) * TILE_DIM * scale + liftPixels, lift);
    }

    private void updateMapPixelCoords() {
        tileToWorld(newMapPixelCoords, movement.getX(), movement.getY(), movement.getLift(), unitScale);
    }

    @Override
    public void setCurrentMapCoords(Vector3 v) {
        v.set(movement.getX(), movement.getY(), movement.getLift());
    }

    @Override
    public void resize(int width, int height) {
        viewport.update(width, height, true);
        mapViewPort.update(width, height, false);
        if (goTo != null) {
            goTo.centerOn(stage);
        }
    }

    @Override
    public void render(float delta) {

        time += delta;

        Gdx.gl.glClearColor(0, 0, 0, 0);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        if (renderer == null) {
            return;
        }

        peek.checkHeld(Gdx.input.isKeyPressed(AreaPeek.KEY));
        updateMouseAim(Gdx.input.getX(), Gdx.input.getY());
        if (movement.isMouseWalking() && !Gdx.input.isButtonPressed(Buttons.RIGHT)) {
            movement.setMouseWalking(false);
        }
        movementCursor.show(movement.getPointerDirection(), mouseInMap && !conversation.isOpen());
        if (portcullises.update(delta, movement.getX(), movement.getY(), movement.getLift(), movement.getHeight())) {
            log(PortcullisInteraction.Result.BLOCKED.message);
        }
        stage.act(delta);
        // Keep the Avatar's walking tile at the same map position at any window size.
        camera.position.set(
                newMapPixelCoords.x + camera.viewportWidth / 2 - POINTER_X,
                newMapPixelCoords.y + camera.viewportHeight / 2 - POINTER_Y,
                0);

        camera.update();

        renderer.setView(camera.combined,
                camera.position.x - camera.viewportWidth / 2 + MAP_SCREEN_X,
                camera.position.y - camera.viewportHeight / 2 + MAP_SCREEN_Y,
                MAP_VIEWPORT_DIM, MAP_VIEWPORT_DIM);

        renderer.setObserver(movement.getX(), movement.getY(), movement.getLift());
        renderer.render();
        updateCharacterHover(Gdx.input.getX(), Gdx.input.getY());
        conversation.fit(GameFrame.panelBounds(viewport.getWorldWidth(), viewport.getWorldHeight(),
                MAP_SCREEN_X, MAP_SCREEN_Y, MAP_VIEWPORT_DIM));

        batch.setProjectionMatrix(stage.getCamera().combined);
        batch.begin();

        frame.draw(batch, viewport.getWorldWidth(), viewport.getWorldHeight(), MAP_SCREEN_X, MAP_SCREEN_Y, MAP_VIEWPORT_DIM);

        Vector3 v = new Vector3();
        setCurrentMapCoords(v);
        int nx = (int) v.x;
        int ny = (int) v.y;
        int sx = nx * 8 / 2048;
        int sy = ny * 8 / 2048;
        int cx = ((nx * 8) - (sx * 2048)) / 128;
        int cy = ((ny * 8) - (sy * 2048)) / 128;
        String location = String.format("[%d, %d, z=%d] region [%d][%d] chunk [%d][%d]", nx, ny, (int) v.z, sy, sx, cy, cx);
        locationLabel.setText(location + (time < statusUntil ? "  " + status : ""));
        locationLabel.setBounds(200, viewport.getWorldHeight() - 44, Math.max(0, viewport.getWorldWidth() - 216), 28);

        batch.end();

        mapStage.act();
        mapStage.draw();

        stage.draw();
        peek.render(batch, viewport.getWorldWidth(), viewport.getWorldHeight(), delta,
                movement.getX(), movement.getY(), movement.getLift());

    }

    @Override
    public boolean keyDown(int keycode) {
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
        if (peek.keyDown(keycode)) {
            movement.clearInput();
            useKeyHeld = false;
            lastClickedWinch = null;
            return true;
        }
        if (peek.isVisible()) {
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
        movement.press(direction);
        return true;
    }

    @Override
    public boolean keyUp(int keycode) {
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

    private void openGoTo() {
        conversation.close();
        peek.dismiss();
        movement.clearInput();
        movementCursor.reset();
        useKeyHeld = false;
        lastClickedWinch = null;
        goTo = new GoToDialog(Ultima7.SKIN, movement.getX(), movement.getY(), (x, y, lift) -> {
            movement.clearInput();
            movement.setPosition(x, y, lift);
            moongates.arrived(x, y, lift);
            updateMapPixelCoords();
            log("Teleported to " + x + ", " + y + ", z=" + lift + ".");
        }, () -> goTo = null);
        goTo.open(stage);
    }

    private void dismissGoTo() {
        if (goTo != null) {
            goTo.dismiss();
        }
    }

    private void updateMouseAim(int screenX, int screenY) {
        mouseUi.set(screenX, screenY);
        viewport.unproject(mouseUi);
        mouseInMap = goTo == null && !peek.isVisible() && mouseUi.x >= MAP_SCREEN_X && mouseUi.x < MAP_SCREEN_X + MAP_VIEWPORT_DIM
                && mouseUi.y >= MAP_SCREEN_Y && mouseUi.y < MAP_SCREEN_Y + MAP_VIEWPORT_DIM;
        if (mouseInMap) {
            // Aim from the center of the Avatar's bottom-right hotspot pixel (its feet).
            movement.aim((mouseUi.x - POINTER_X - (TILE_DIM - 0.5f) * unitScale) / unitScale,
                    (mouseUi.y - POINTER_Y - 0.5f * unitScale) / unitScale);
        } else {
            movement.aim(0, 0);
        }
    }

    private ObjectEntry characterAt(int screenX, int screenY) {
        ObjectEntry picked = objectAt(screenX, screenY);
        return picked != null && picked.npc != null ? picked : null;
    }

    private ObjectEntry objectAt(int screenX, int screenY) {
        updateMouseAim(screenX, screenY);
        if (!mouseInMap) {
            return null;
        }
        mouseWorld.set(screenX, screenY);
        mapViewPort.unproject(mouseWorld);
        return renderer.pickObject(mouseWorld.x / unitScale,
                MAP_TILE_HEIGHT * TILE_DIM - mouseWorld.y / unitScale);
    }

    private void updateCharacterHover(int screenX, int screenY) {
        ObjectEntry actor = characterAt(screenX, screenY);
        characterName.setVisible(actor != null);
        if (!characterName.isVisible()) {
            return;
        }
        characterName.setText(ConversationWorld.name(actor));
        characterName.pack();
        characterName.setPosition(Math.min(mouseUi.x + 14, MAP_SCREEN_X + MAP_VIEWPORT_DIM - characterName.getWidth()),
                Math.min(mouseUi.y + 18, MAP_SCREEN_Y + MAP_VIEWPORT_DIM - characterName.getHeight()));
    }

    @Override
    public boolean mouseMoved(int screenX, int screenY) {
        super.mouseMoved(screenX, screenY);
        updateMouseAim(screenX, screenY);
        return mouseInMap;
    }

    @Override
    public boolean touchDown(int screenX, int screenY, int pointer, int button) {
        if (goTo != null) {
            return false;
        }
        if (peek.isVisible()) {
            return true;
        }
        updateMouseAim(screenX, screenY);
        ObjectEntry clicked = button == Buttons.LEFT && mouseInMap ? objectAt(screenX, screenY) : null;
        if (clicked != null && clicked.npc != null && clicked.npc.id != 0) {
            movement.clearInput();
            useKeyHeld = false;
            lastClickedWinch = null;
            movementCursor.reset();
            characterName.setVisible(false);
            conversation.start(clicked);
            return true;
        }
        if (conversation.isOpen()) {
            return mouseInMap;
        }
        if (button == Buttons.RIGHT && mouseInMap) {
            movement.setMouseWalking(true);
            return true;
        }
        if (button == Buttons.LEFT && mouseInMap) {
            ObjectEntry object = clicked;
            if (object != null && PortcullisInteraction.isWinch(object.shapeIndex)) {
                float dx = mouseUi.x - lastWinchClickX;
                float dy = mouseUi.y - lastWinchClickY;
                if (object == lastClickedWinch && time - lastWinchClickTime <= 0.35f && dx * dx + dy * dy <= 144) {
                    lastClickedWinch = null;
                    movement.clearInput();
                    log(portcullises.activate(object, movement.getX(), movement.getY(), movement.getLift(), movement.getHeight()).message);
                } else {
                    lastClickedWinch = object;
                    lastWinchClickTime = time;
                    lastWinchClickX = mouseUi.x;
                    lastWinchClickY = mouseUi.y;
                }
                return true;
            }
            lastClickedWinch = null;
        }
        return false;
    }

    @Override
    public boolean touchDragged(int screenX, int screenY, int pointer) {
        updateMouseAim(screenX, screenY);
        return movement.isMouseWalking();
    }

    @Override
    public boolean touchUp(int screenX, int screenY, int pointer, int button) {
        updateMouseAim(screenX, screenY);
        if (button == Buttons.RIGHT && movement.isMouseWalking()) {
            movement.setMouseWalking(false);
            return true;
        }
        return false;
    }

    @Override
    public void finishTurn(int currentX, int currentY) {
        Moongates.Destination destination = moongates.step(movement);
        if (destination != null) {
            updateMapPixelCoords();
            movementCursor.reset();
            lastClickedWinch = null;
            log("Moongate to " + destination.name + ".");
        }
    }

    @Override
    public void log(String s) {
        status = s;
        statusUntil = time + 2;
    }

    @Override
    public boolean scrolled(float amountX, float amountY) {
        return false;
    }

    @Override
    public boolean touchCancelled(int screenX, int screenY, int pointer, int button) {
        boolean wasWalking = movement.isMouseWalking();
        movement.setMouseWalking(false);
        return wasWalking;
    }

    @Override
    public void dispose() {
        conversation.dispose();
        dismissGoTo();
        peek.dispose();
        movement.clearInput();
        movementCursor.dispose();
        renderer.dispose();
        frame.dispose();
        batch.dispose();
        debugGridTexture.dispose();
        mapStage.dispose();
        stage.dispose();
    }

    public class GameTimer implements Runnable {

        public boolean active = true;

        @Override
        public void run() {
            if (active) {

            }
        }
    }

    public class AvatarMovementTimer implements Runnable {

        @Override
        public void run() {
            if (goTo == null && !peek.isVisible() && !conversation.isOpen() && movement.step()) {
                updateMapPixelCoords();
                finishTurn(movement.getX(), movement.getY());
            }
        }
    }
}
