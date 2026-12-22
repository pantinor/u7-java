package ultima7;

import com.badlogic.gdx.utils.TimeUtils;
import java.util.List;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class ItemInteraction {

    enum Action {
        TAKE, SPELLBOOK, FOOD, TORCH, MAP, READ, UNLOCK, CONTAINER, EQUIP,
        BED, WINCH, SWITCH, DOOR, SCRIPT, NONE
    }

    private ObjectEntry previous;
    private Object source;
    private long time;
    private float x, y;

    void reset() {
        previous = null;
        source = null;
    }

    boolean twice(ObjectEntry item, Object surface, float px, float py) {
        long now = TimeUtils.nanoTime();
        float dx = x - px, dy = y - py;
        if (item != null && previous == item && source == surface && now - time <= 350_000_000L
                && dx * dx + dy * dy <= 144) {
            reset();
            return true;
        }
        previous = item;
        source = surface;
        time = now;
        x = px;
        y = py;
        return false;
    }

    static Action action(Inventory inventory, ObjectEntry item, boolean fromContainer, boolean explicitUse) {
        if (item == null || item.npc != null || item.egg != null) {
            return Action.NONE;
        }
        if (fromContainer) {
            return Action.TAKE;
        }
        boolean carried = inventory.carried(item);
        if (carried && item.spellbook != null) {
            return Action.SPELLBOOK;
        }
        if (UsecodeWorld.isFood(item) || UsecodeWorld.isFountain(item)) {
            return Action.FOOD;
        }
        if (Inventory.isTorch(item)) {
            return Action.TORCH;
        }
        if (item.shapeIndex == 178) {
            return Action.MAP;
        }
        if (ReadingView.readable(item)) {
            return Action.READ;
        }
        if (carried && inventory.locked(item)) {
            return Action.UNLOCK;
        }
        if (inventory.container(item)) {
            return Action.CONTAINER;
        }
        if (!carried) {
            if (UsecodeWorld.isBed(item)) {
                return Action.BED;
            }
            if (PortcullisInteraction.isWinch(item.shapeIndex)) {
                return Action.WINCH;
            }
            if (UsecodeScheduler.isWallControl(item)) {
                return Action.SWITCH;
            }
            if (DoorInteraction.pairedShape(item.shapeIndex) >= 0) {
                return Action.DOOR;
            }
        }
        ShapeRecord shape = inventory.record(item);
        if (carried && !explicitUse && item.shapeIndex != Shapes.SOUL_CAGE
                && item.shapeIndex != 641 && item.shapeIndex != 627 && item.shapeIndex != 340
                && item.shapeIndex != 159 && item.shapeIndex != 662 && item.shapeIndex != 785
                && (inventory.readied(item) || shape != null && (shape.readyType >= 0 || shape.damage >= 0 || shape.armor >= 0))) {
            return Action.EQUIP;
        }
        return Action.SCRIPT;
    }

    static List<Object> target(ObjectEntry item) {
        ObjectEntry owner = Inventory.outermost(item);
        return List.of(item, ActorMotion.x(owner), ActorMotion.y(owner), owner.tz);
    }

    static List<Object> tile(int x, int y, int lift) {
        return List.of(0, x, y, lift);
    }
}
