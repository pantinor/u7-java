package ultima7;

import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

/** A shot keeps its launch stats and trajectory even if the shooter moves or dies. */
final class Projectile {
    final ObjectEntry actor, target, item;
    final CombatResolver.Stats attack;
    final RangedAttack shot;
    final boolean returning;
    float x, y, z;
    int endX, endY, endZ, ground, direction;
    double age;
    boolean blocked;

    Projectile(WorldCollision map, ObjectEntry actor, ObjectEntry target, CombatResolver.Stats attack) {
        this.actor = actor;
        this.target = target;
        this.attack = attack;
        shot = attack.shot;
        returning = false;
        aim(map, actor);
        x = endX;
        y = endY;
        z = endZ;
        aim(map, target);
        item = shot.release();
    }

    Projectile(WorldCollision map, Projectile outbound) {
        actor = outbound.actor;
        target = actor;
        attack = outbound.attack;
        shot = outbound.shot;
        returning = true;
        item = null;
        x = outbound.x;
        y = outbound.y;
        z = outbound.z;
        aim(map, actor);
    }

    private void aim(WorldCollision map, ObjectEntry object) {
        ShapeRecord shape = map.record(object.shapeIndex);
        endX = ActorMotion.x(object) - shape.get3dXtiles(object.frameIndex) / 2;
        endY = ActorMotion.y(object) - shape.get3dYtiles(object.frameIndex) / 2;
        ground = object.tz;
        endZ = ground + Math.max(0, shape.get3dHeight() - 1);
        direction = Math.round((float) (Math.atan2(endX - x, y - endY) * 8 / Math.PI)) & 15;
    }

    int frame() {
        return 8 + ((direction + (int) (age / NpcSimulation.STEP_SECONDS) * shot.weapon.rotation) & 15);
    }

    boolean advance(double elapsed, WorldCollision map) {
        age += elapsed;
        if ((returning || shot.ammo != null && shot.ammo.homing) && target.currentChunk != null) {
            aim(map, target);
        }
        float dx = endX - x, dy = endY - y, dz = endZ - z;
        float distance = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        float step = (float) (elapsed * shot.weapon.missileSpeed / NpcSimulation.STEP_SECONDS);
        float fraction = distance == 0 ? 1 : Math.min(1, step / distance);
        float nx = x + dx * fraction, ny = y + dy * fraction, nz = z + dz * fraction;
        if (!returning && !shot.unblockable && !map.clearFlight(actor, target,
                Math.round(x), Math.round(y), Math.round(z), Math.round(nx), Math.round(ny), Math.round(nz), false)) {
            blocked = true;
            return true;
        }
        x = nx;
        y = ny;
        z = nz;
        return fraction == 1 || age >= 8;
    }

    boolean near(WorldCollision map, ObjectEntry object, int radius) {
        ShapeRecord shape = map.record(object.shapeIndex);
        return Math.abs(ActorMotion.x(object) - shape.get3dXtiles(object.frameIndex) / 2 - x) <= radius
                && Math.abs(ActorMotion.y(object) - shape.get3dYtiles(object.frameIndex) / 2 - y) <= radius
                && Math.abs(object.tz - ground) <= radius;
    }
}
