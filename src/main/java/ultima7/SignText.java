package ultima7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import ultima7.Constants.ObjectEntry;

final class SignText {

    final int gump;
    final List<String> lines;

    SignText(int gump, Object value) {
        area(gump); // Reject unsupported layouts before creating a display.
        this.gump = gump;
        List<String> result = new ArrayList<>();
        for (Object line : Usecode.list(value)) {
            result.add(line instanceof String ? decode((String) line) : "");
        }
        if (result.isEmpty()) {
            result.add("");
        }
        lines = Collections.unmodifiableList(result);
    }

    static boolean readable(ObjectEntry item) {
        if (item == null) {
            return false;
        }
        switch (item.shapeIndex) {
            case 379:
            case 715:
            case 820:
                return true;
            default:
                return false;
        }
    }

    static String decode(String raw) {
        return raw.replace("(", "TH").replace(")", "EE").replace("*", "NG")
                .replace("+", "EA").replace(",", "ST").replace('|', ' ').toUpperCase(Locale.ROOT);
    }

    static int[] area(int gump) {
        switch (gump) {
            case 49:
                return new int[]{0, 4, 196, 92};
            case 50:
                return new int[]{0, 8, 200, 112};
            case 51:
                return new int[]{0, 4, 232, 96};
            case 55:
                return new int[]{48, 30, 146, 118};
            default:
                throw new IllegalArgumentException("Unsupported sign gump " + gump);
        }
    }
}
