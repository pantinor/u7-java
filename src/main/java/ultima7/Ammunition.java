package ultima7;

import java.nio.ByteBuffer;

/** Black Gate AMMO.DAT. One shape can have both weapon and ammunition records. */
final class Ammunition {
    final int family, sprite, damage, type, powers, drop;
    final boolean lucky, autoHit, returns, noBlocking, explodes, homing;

    Ammunition(ByteBuffer data, int pos) {
        family = data.getShort(pos + 2);
        sprite = data.getShort(pos + 4);
        damage = data.get(pos + 6) & 255;
        int flags = data.get(pos + 7) & 255;
        lucky = (flags & 1) != 0;
        autoHit = (flags & 2) != 0;
        returns = (flags & 4) != 0;
        noBlocking = (flags & 8) != 0;
        drop = (flags >> 4) & 3;
        homing = drop == 3;
        explodes = (flags & 64) != 0;
        type = (data.get(pos + 9) & 255) >> 4;
        powers = data.get(pos + 10) & 255;
    }
}
