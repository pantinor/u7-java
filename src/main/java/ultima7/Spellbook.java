package ultima7;

import java.nio.ByteBuffer;

final class Spellbook {

    static final int SHAPE = 761;
    final byte[] circles = new byte[9];
    int bookmark = -1;

    static Spellbook read(ByteBuffer data, int start) {
        Spellbook book = new Spellbook();

        for (int i = 0; i < 9; i++) {
            book.circles[i] = data.get(start + (i < 5 ? 4 : 5) + i);
        }
        int mark = data.get(start + 17) & 255;
        if (mark < 72) {
            book.bookmark = mark;
        }
        return book;
    }

    boolean knows(int spell) {
        return spell >= 0 && spell < 72 && (circles[spell / 8] & (1 << (spell % 8))) != 0;
    }

    int combatSpell() {
        return knows(bookmark) && SpellCatalog.offensive(bookmark) ? bookmark : -1;
    }

    boolean learn(int spell) {
        if (spell < 0 || spell >= 72 || knows(spell)) {
            return false;
        }
        circles[spell / 8] |= 1 << (spell % 8);
        return true;
    }
}
