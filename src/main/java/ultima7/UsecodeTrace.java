package ultima7;

import java.util.List;
import ultima7.GameData.ObjectEntry;

/**
 * Opt in with -Dultima7.traceUsecode=true. Offsets are relative to the first
 * opcode.
 */
final class UsecodeTrace {

    static final boolean ENABLED = Boolean.getBoolean("ultima7.traceUsecode");
    // The VM can re-enter through an intrinsic. A task retains the site that created it.
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    static String site() {
        return CURRENT.get();
    }

    static void set(String site) {
        if (site == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(site);
        }
    }

    static String location(int function, int offset, int event, Object caller) {
        int shape = caller instanceof ObjectEntry ? ((ObjectEntry) caller).shapeIndex : -1;
        return String.format("%04X+%04X event=%d caller=%d", function, offset, event, shape);
    }

    static void intrinsic(String location, int id, Object result) {
        if (result instanceof ObjectEntry) {
            result = "shape-" + ((ObjectEntry) result).shapeIndex;
        } else if (result instanceof List<?>) {
            result = "list-" + ((List<?>) result).size();
        } else if (result instanceof String) {
            result = "text";
        }
        System.err.printf("UC %s intrinsic=%02X outcome=%s%n", location, id, result);
    }

    static void command(String origin, ObjectEntry target, int index, int op, String outcome) {
        System.err.printf("UC %s target=%d index=%d command=%02X outcome=%s%n",
                origin == null ? "engine" : origin, target.shapeIndex, index, op, outcome);
    }
}
