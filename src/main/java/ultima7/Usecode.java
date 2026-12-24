package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class Usecode {

    static final int NPC_PROXIMITY = 0, DOUBLE_CLICK = 1, INTERNAL = 2, EGG_PROXIMITY = 3, WEAPON = 4;
    static final int ARREST = 0x625;

    interface World {

        Object intrinsic(int id, Object[] args, Object caller);
    }

    enum Wait {
        TEXT, BOOK, SIGN, CHOICE, NUMBER, TARGET, SPELLBOOK, DONE, ERROR
    }

    private final Map<Integer, Function> functions = new LinkedHashMap<>();

    Usecode(Path path) throws IOException {
        this(Files.readAllBytes(path));
    }

    Usecode(byte[] bytes) {
        ByteBuffer input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        while (input.hasRemaining()) {
            require(input, 4);
            int id = input.getShort() & 65535;
            int size = input.getShort() & 65535;
            if (id == 0xfffe || id == 0xffff) {
                throw new IllegalArgumentException("Extended Usecode is not supported");
            }
            require(input, size);
            ByteBuffer body = input.slice().order(ByteOrder.LITTLE_ENDIAN);
            body.limit(size);
            input.position(input.position() + size);
            require(body, 2);
            int textSize = body.getShort() & 65535;
            require(body, textSize + 6);
            byte[] text = new byte[textSize];
            body.get(text);
            int args = body.getShort() & 65535;
            int locals = body.getShort() & 65535;
            int externCount = body.getShort() & 65535;
            require(body, externCount * 2);
            int[] externs = new int[externCount];
            for (int n = 0; n < externCount; n++) {
                externs[n] = body.getShort() & 65535;
            }
            byte[] code = new byte[body.remaining()];
            body.get(code);
            if (id == 0x922 && args == 4) {
                fixTrainingFeeCheck(code);
            }
            if (functions.put(id, new Function(id, args, locals, text, externs, code)) != null) {
                throw new IllegalArgumentException("Duplicate Usecode function " + id);
            }
        }
    }

    private static void fixTrainingFeeCheck(byte[] code) {
        byte[] check = {0x38, 0x28, 0, 4, 0x12, 6, 0, 0x21, 6, 0, 0x21, 2, 0, 0x16, 0x10, 5};
        int start = 28;
        if (code.length >= start + check.length && Arrays.equals(code, start, start + check.length, check, 0, check.length)) {
            code[start + 13] = 0x18; // GE
        }
    }

    private static void require(ByteBuffer b, int count) {
        if (count < 0 || b.remaining() < count) {
            throw new IllegalArgumentException("Truncated Usecode function");
        }
    }

    String incantation(int spell) {
        Function function = functions.get(SpellCatalog.BASE + spell);
        return function == null || function.text.length == 0 ? "" : function.string(0).replace("@", "").trim();
    }

    boolean hasFunction(int id) {
        return functions.containsKey(id);
    }

    Session start(int function, Object caller, byte[] flags, World world) {
        return start(function, caller, DOUBLE_CLICK, flags, world);
    }

    Session start(int function, Object caller, int event, byte[] flags, World world) {
        return new Session(function, caller, event, flags, world);
    }

    final class Session {

        private final World world;
        private final byte[] flags;
        private final Deque<Frame> frames = new ArrayDeque<>();
        private final List<Object> stack = new ArrayList<>();
        private final List<String> answers = new ArrayList<>();
        private final Deque<List<String>> answerStack = new ArrayDeque<>();
        private final StringBuilder speech = new StringBuilder();
        private final List<String> transcript = new ArrayList<>();
        private final List<Object> speakers = new ArrayList<>();
        private Wait wait = Wait.DONE;
        private List<GameData.ObjectEntry> purchaseBooks = List.of();
        private int purchaseSpell;
        private String choice;
        private String error;
        private boolean foundAnswer;
        private int menuReturn; // 0=CONVERSE, 1=string intrinsic, 2=index intrinsic
        private boolean menuPush;
        private int minimum, maximum, step, initial;
        private final Object initialCaller;
        private final int initialEvent;
        private Object speaker;
        private int faceFrame;
        private boolean bookMode, scrollMode, bookDisplayed, mapRequested;
        private final StringBuilder bookText = new StringBuilder();
        private SignText sign;

        Session(int function, Object caller, int event, byte[] flags, World world) {
            this.world = world;
            this.flags = flags;
            initialCaller = caller;
            initialEvent = event;
            speaker = caller;
            try {
                call(function, caller, event);
                run();
            } catch (RuntimeException ex) {
                fail(ex);
            }
        }

        Wait waiting() {
            return wait;
        }

        boolean arrestPending() {
            // The prompts run in nested functions (090A for Yes/No, 084B for gold).
            Frame root = frames.peekLast();
            return root != null && root.fun.id == ARREST && initialEvent == DOUBLE_CLICK;
        }

        List<String> transcript() {
            return Collections.unmodifiableList(transcript);
        }

        Object speakerAt(int index) {
            return speakers.get(index);
        }

        List<String> choices() {
            return wait == Wait.CHOICE ? Collections.unmodifiableList(answers) : Collections.emptyList();
        }

        String error() {
            return error;
        }

        Object speaker() {
            return speaker;
        }

        int faceFrame() {
            return faceFrame;
        }

        String bookText() {
            return bookText.toString();
        }

        boolean isScroll() {
            return scrollMode;
        }

        boolean mapRequested() {
            return mapRequested;
        }

        SignText sign() {
            return sign;
        }

        int minimum() {
            return minimum;
        }

        int maximum() {
            return maximum;
        }

        int step() {
            return step;
        }

        int initial() {
            return initial;
        }

        void advance() {
            if (wait == Wait.TEXT || wait == Wait.BOOK || wait == Wait.SIGN) {
                if (wait == Wait.BOOK) {
                    bookDisplayed = true;
                }
                resume();
            }
        }

        void choose(String answer) {
            if (wait != Wait.CHOICE || !answers.contains(answer)) {
                return;
            }
            choice = answer;
            transcript.add("> " + answer);
            speakers.add(-356);
            if (menuReturn != 0 && menuPush) {
                push(menuReturn == 1 ? answer : answers.indexOf(answer) + 1);
            }
            if (menuReturn != 0) {
                choice = null;
            }
            resume();
        }

        boolean number(int number) {
            if (wait != Wait.NUMBER || number < minimum || number > maximum || (number - minimum) % step != 0) {
                return false;
            }
            if (menuPush) {
                push(number);
            }
            transcript.add("> " + number);
            speakers.add(-356);
            resume();
            return true;
        }

        List<GameData.ObjectEntry> purchaseBooks() {
            return purchaseBooks;
        }

        int purchaseSpell() {
            return purchaseSpell;
        }

        boolean selectSpellbook(int index) {
            if (wait != Wait.SPELLBOOK || index < -1 || index >= purchaseBooks.size()) return false;
            if (index == -1) {
                ret(0, true);
            } else {
                GameData.ObjectEntry book = purchaseBooks.get(index);
                if (book.spellbook.knows(purchaseSpell) || !((UsecodeWorld) world).merchantBooks().contains(book)) return false;
                push(book);
            }
            purchaseBooks = List.of();
            resume();
            return true;
        }

        boolean selectTarget(Object result) {
            if (wait != Wait.TARGET) return false;
            if (menuPush) push(result);
            resume();
            return true;
        }

        private void resume() {
            try {
                run();
            } catch (RuntimeException ex) {
                fail(ex);
            }
        }

        void interrupted() {
            if (initialEvent == EGG_PROXIMITY && initialCaller instanceof GameData.ObjectEntry) {
                EggActivation.retry((GameData.ObjectEntry) initialCaller);
            }
        }

        private void fail(RuntimeException ex) {
            interrupted();
            Frame f = frames.peek();
            error = (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage())
                    + (f == null ? "" : String.format(" (Usecode %04X:%04X)", f.fun.id, f.ip));
            frames.clear();
            wait = Wait.ERROR;
        }

        private void call(int id, Object caller, int event) {
            Function function = functions.get(id);
            if (function == null) {
                throw new IllegalStateException(String.format("Missing Usecode function %04X", id));
            }
            if (frames.size() >= 128) {
                throw new IllegalStateException("Usecode call depth exceeded");
            }
            Frame parent = frames.peek();
            Frame frame = new Frame(function, caller, event);

            int count = Math.max(0, function.args - (id < 0x800 ? 1 : 0));
            int available = parent == null ? 0 : stack.size() - parent.base;
            while (available++ < count) {
                push(0);
            }
            for (int n = count - 1; n >= 0; n--) {
                frame.locals[n] = pop();
            }
            frame.base = stack.size();
            frames.push(frame);
        }

        private void ret(Object result, boolean value) {
            Frame f = frames.pop();
            while (stack.size() > f.base) {
                stack.remove(stack.size() - 1);
            }
            if (value) {
                push(result);
            }
        }

        private void run() {
            wait = Wait.DONE;
            int budget = 100000;
            while (!frames.isEmpty() && wait == Wait.DONE) {
                if (--budget == 0) {
                    throw new IllegalStateException("Usecode instruction limit exceeded");
                }
                Frame f = frames.peek();
                int op = f.u8();
                int a, b, jump, local;
                Object left, right;
                switch (op) {
                    case 0x02: {
                        int counter = f.u16(), total = f.u16(), item = f.u16(), array = f.u16();
                        jump = f.s16();
                        List<Object> values = list(f.locals[array]);
                        int next = f.initLoop ? 0 : integer(f.locals[counter]);
                        f.initLoop = false;
                        f.locals[total] = values.size();
                        if (next >= values.size()) {
                            f.jump(jump);
                        } else {
                            f.locals[item] = values.get(next);
                            f.locals[counter] = next + 1;
                        }
                        break;
                    }
                    case 0x04:
                        jump = f.s16();
                        foundAnswer = false;
                        if (answers.isEmpty()) {
                            f.jump(jump);
                        } else {
                            choice = null;
                            menuReturn = 0;
                            wait = Wait.CHOICE;
                        }
                        break;
                    case 0x05:
                        jump = f.s16();
                        if (!truth(pop())) {
                            f.jump(jump);
                        }
                        break;
                    case 0x06:
                        jump = f.s16();
                        f.jump(jump);
                        break;
                    case 0x07: {
                        int count = f.u16();
                        jump = f.s16();
                        boolean match = false;
                        while (count-- > 0) {
                            Object v = pop();
                            if (!foundAnswer && Objects.equals(v, choice)) {
                                match = true;
                            }
                        }
                        if (match) {
                            foundAnswer = true;
                        } else {
                            f.jump(jump);
                        }
                        break;
                    }
                    case 0x09:
                        right = pop();
                        left = pop();
                        push(add(left, right));
                        break;
                    case 0x0a:
                        b = integer(pop());
                        a = integer(pop());
                        push(a - b);
                        break;
                    case 0x0b:
                        b = integer(pop());
                        a = integer(pop());
                        push(b == 0 ? 0 : a / b);
                        break;
                    case 0x0c:
                        b = integer(pop());
                        a = integer(pop());
                        push(a * b);
                        break;
                    case 0x0d:
                        b = integer(pop());
                        a = integer(pop());
                        push(b == 0 ? 0 : a % b);
                        break;
                    case 0x0e:
                        right = pop();
                        left = pop();
                        push(bool(truth(left) && truth(right)));
                        break;
                    case 0x0f:
                        right = pop();
                        left = pop();
                        push(bool(truth(left) || truth(right)));
                        break;
                    case 0x10:
                        push(bool(!truth(pop())));
                        break;
                    case 0x12:
                        local = f.u16();
                        f.locals[local] = copy(pop());
                        break;
                    case 0x13:
                        push(1);
                        break;
                    case 0x14:
                        push(0);
                        break;
                    case 0x16:
                        b = integer(pop());
                        a = integer(pop());
                        push(bool(a > b));
                        break;
                    case 0x17:
                        b = integer(pop());
                        a = integer(pop());
                        push(bool(a < b));
                        break;
                    case 0x18:
                        b = integer(pop());
                        a = integer(pop());
                        push(bool(a >= b));
                        break;
                    case 0x19:
                        b = integer(pop());
                        a = integer(pop());
                        push(bool(a <= b));
                        break;
                    case 0x1a:
                        right = pop();
                        left = pop();
                        push(bool(!equal(left, right)));
                        break;
                    case 0x1c:
                        speech.append(f.fun.string(f.u16()));
                        break;
                    case 0x1d:
                        push(f.fun.string(f.u16()));
                        break;
                    case 0x1e: {
                        int count = f.u16();
                        List<Object> array = new ArrayList<>();
                        while (count-- > 0) {
                            array.addAll(list(pop()));
                        }
                        push(array);
                        break;
                    }
                    case 0x1f:
                        push(f.s16());
                        break;
                    case 0x21:
                        push(copy(f.locals[f.u16()]));
                        break;
                    case 0x22:
                        right = pop();
                        left = pop();
                        push(bool(equal(left, right)));
                        break;
                    case 0x24:
                        call(f.fun.externs[f.u16()], f.caller, f.event);
                        break;
                    case 0x25:
                    case 0x2c:
                        ret(0, false);
                        break;
                    case 0x26:
                        local = f.u16();
                        a = integer(pop());
                        push(element(f.locals[local], a));
                        break;
                    case 0x2d:
                        ret(pop(), true);
                        break;
                    case 0x2e:
                        f.initLoop = true;
                        break;
                    case 0x2f:
                        speech.append(string(first(f.locals[f.u16()])));
                        break;
                    case 0x30:
                        right = pop();
                        left = first(pop());
                        boolean contains = false;
                        if (right instanceof List) {
                            for (Object item : list(right)) {
                                if (equal(item, left)) {
                                    contains = true;
                                }
                            }
                        }
                        push(bool(contains));
                        break;
                    case 0x31:
                        f.u16();
                        jump = f.s16();
                        if (foundAnswer) {
                            f.jump(jump);
                        } else {
                            foundAnswer = true;
                        }
                        break;
                    case 0x32:
                        ret(0, true);
                        break;
                    case 0x33:
                        if (speech.length() > 0) {
                            if (bookMode) {
                                if (bookText.length() > 0 && bookText.charAt(bookText.length() - 1) != '*') {
                                    bookText.append('~');
                                }
                                bookText.append(speech);
                            } else {
                                transcript.add(cleanText(speech.toString()));
                                speakers.add(speaker);
                                wait = Wait.TEXT;
                            }
                            speech.setLength(0);
                        }
                        break;
                    case 0x38:
                    case 0x39: {
                        int id = f.u16(), count = f.u8();
                        Object[] args = new Object[count];
                        for (int n = 0; n < count; n++) {
                            args[n] = pop();
                        }
                        // BG spell vendors look up the first party book after confirmation
                        // and the price check. Leave teaching and payment to the original script.
                        if (id == Intrinsic.FIND_OBJECT.id && op == 0x38 && (f.fun.id == 0x923 || f.fun.id == 0x924)
                                && count == 4 && integer(args[0]) == -357 && integer(args[1]) == Spellbook.SHAPE
                                && world instanceof UsecodeWorld) {
                            var books = ((UsecodeWorld) world).merchantBooks();
                            if (UsecodeTrace.ENABLED) {
                                UsecodeTrace.intrinsic(UsecodeTrace.location(f.fun.id, f.ip - 4, f.event, f.caller),
                                        id, books.size() > 1 ? Wait.SPELLBOOK : books.size());
                            }
                            if (books.size() > 1) {
                                purchaseSpell = integer(f.locals[1]);
                                purchaseBooks = List.copyOf(books);
                                wait = Wait.SPELLBOOK;
                            } else {
                                push(books.isEmpty() ? 0 : books.get(0));
                            }
                            break;
                        }
                        Object result;
                        if (UsecodeTrace.ENABLED) {
                            String previous = UsecodeTrace.site();
                            UsecodeTrace.set(UsecodeTrace.location(f.fun.id, f.ip - 4, f.event, f.caller));
                            try {
                                result = intrinsic(id, args, op == 0x38);
                                UsecodeTrace.intrinsic(UsecodeTrace.site(), id, wait == Wait.DONE ? result : wait);
                            } catch (RuntimeException ex) {
                                UsecodeTrace.intrinsic(UsecodeTrace.site(), id, Wait.ERROR);
                                throw ex;
                            } finally {
                                UsecodeTrace.set(previous);
                            }
                        } else {
                            result = intrinsic(id, args, op == 0x38);
                        }
                        if (result == Wait.TARGET) {
                            // The frame already points past the intrinsic. Resume with its return value.
                            menuPush = op == 0x38;
                            wait = Wait.TARGET;
                        } else if (op == 0x38 && wait != Wait.CHOICE && wait != Wait.NUMBER) {
                            push(result);
                        }
                        break;
                    }
                    case 0x3e:
                        push(f.caller);
                        break;
                    case 0x3f:
                        frames.clear();
                        break;
                    case 0x40:
                        choice = null;
                        break;
                    case 0x42:
                        a = f.u16();
                        push(a < flags.length ? flags[a] & 255 : 0);
                        break;
                    case 0x43:
                        a = f.u16();
                        b = integer(pop());
                        if (a >= flags.length) {
                            throw new IllegalStateException("Invalid global flag " + a);
                        }
                        flags[a] = (byte) b;
                        break;
                    case 0x44:
                        push(f.u8());
                        break;
                    case 0x46: {
                        local = f.u16();
                        int index = integer(pop()) - 1;
                        Object value = pop();
                        if (index >= 4096) {
                            throw new IllegalStateException("Usecode array too large");
                        }
                        if (index >= 0) {
                            List<Object> array = new ArrayList<>(list(f.locals[local]));
                            while (array.size() <= index) {
                                array.add(0);
                            }
                            array.set(index, copy(value));
                            f.locals[local] = array;
                        }
                        break;
                    }
                    case 0x47:
                        left = pop();
                        a = f.u16();
                        call(a, left, f.event);
                        break;
                    case 0x48:
                        push(f.event);
                        break;
                    case 0x4a:
                        right = pop();
                        left = pop();
                        List<Object> array = new ArrayList<>(list(left));
                        array.addAll(list(right));
                        push(array);
                        break;
                    case 0x4b:
                        f.event = integer(pop());
                        break;
                    default:
                        throw new UnsupportedOperationException(String.format("Unsupported opcode %02X", op));
                }
            }
            if (frames.isEmpty() && bookMode && bookText.length() > 0 && !bookDisplayed) {
                wait = Wait.BOOK;
            }
        }

        private Object intrinsic(int id, Object[] args, boolean returns) {
            Intrinsic intrinsic = Intrinsic.fromId(id);
            switch (intrinsic) {
                case RESET_CONV_FACE:
                    speaker = initialCaller;
                    faceFrame = 0;
                    return 0;
                case SHOW_NPC_FACE:
                    speaker = args[0];
                    faceFrame = integer(args[1]);
                    return 0;
                case REMOVE_NPC_FACE:
                    return 0; // Portrait removal; transcript remains readable.
                case ADD_ANSWER:
                    for (Object v : list(args[0])) {
                        if (v instanceof String) {
                            answers.remove(v);
                            answers.add((String) v);
                        }
                    }
                    return 0;
                case REMOVE_ANSWER:
                    for (Object v : list(args[0])) {
                        answers.remove(v);
                    }
                    return 0;
                case PUSH_ANSWERS:
                    answerStack.push(new ArrayList<>(answers));
                    answers.clear();
                    return 0;
                case POP_ANSWERS:
                    if (!answerStack.isEmpty()) {
                        answers.clear();
                        answers.addAll(answerStack.pop());
                        choice = null;
                    }
                    return 0;
                case CLEAR_ANSWERS:
                    answers.clear();
                    return 0;
                case SELECT_FROM_MENU:
                case SELECT_FROM_MENU2:
                    choice = null;
                    if (answers.isEmpty()) {
                        return intrinsic == Intrinsic.SELECT_FROM_MENU ? "" : 0;
                    }
                    menuReturn = intrinsic == Intrinsic.SELECT_FROM_MENU ? 1 : 2;
                    menuPush = returns;
                    wait = Wait.CHOICE;
                    return 0;
                case INPUT_NUMERIC_VALUE:
                    minimum = integer(args[0]);
                    maximum = integer(args[1]);
                    step = Math.max(1, integer(args[2]));
                    initial = integer(args[3]);
                    if (maximum < minimum) {
                        throw new IllegalStateException("Invalid numeric prompt");
                    }
                    menuPush = returns;
                    wait = Wait.NUMBER;
                    return 0;
                case GET_ARRAY_SIZE:
                    return args[0] instanceof List ? ((List<?>) args[0]).size() : 0;
                case BOOK_MODE: {
                    Object item = first(args[0]);
                    scrollMode = item instanceof GameData.ObjectEntry && ((GameData.ObjectEntry) item).shapeIndex == 797;
                    bookMode = true;
                    return 0;
                }
                case DISPLAY_RUNES:
                    sign = new SignText(integer(args[0]), args[1]);
                    wait = Wait.SIGN;
                    return 0;
                case DISPLAY_MAP:
                    mapRequested = true;
                    return 0;
                default:
                    return world.intrinsic(id, args, frames.peek().caller);
            }
        }

        private void push(Object v) {
            if (stack.size() >= 8192) {
                throw new IllegalStateException("Usecode stack too large");
            }
            stack.add(v == null ? 0 : v);
        }

        private Object pop() {
            if (stack.isEmpty() || (!frames.isEmpty() && stack.size() <= frames.peek().base)) {
                throw new IllegalStateException("Usecode stack underflow");
            }
            return stack.remove(stack.size() - 1);
        }
    }

    static String cleanText(String text) {
        // U7's ~ is a paragraph separator and * is a click-to-continue marker.
        return text.replace("~~", "\n\n").replace('~', '\n').replace("*", "\n\n").replace('@', '"').trim();
    }

    static Object first(Object v) {
        return v instanceof List ? (((List<?>) v).isEmpty() ? 0 : ((List<?>) v).get(0)) : v;
    }

    static int integer(Object v) {
        v = first(v);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }

    static boolean truth(Object v) {
        if (v instanceof List) {
            return !((List<?>) v).isEmpty();
        }
        return v instanceof Number ? integer(v) != 0 : v != null;
    }

    static int bool(boolean v) {
        return v ? 1 : 0;
    }

    static String string(Object v) {
        return v instanceof String ? (String) v : Integer.toString(integer(v));
    }

    static Object element(Object v, int index) {
        List<Object> a = list(v);
        return index > 0 && index <= a.size() ? copy(a.get(index - 1)) : 0;
    }

    static boolean equal(Object a, Object b) {
        if (a instanceof List && b instanceof List) {
            List<Object> left = list(a), right = list(b);
            if (left.size() != right.size()) {
                return false;
            }
            for (int n = 0; n < left.size(); n++) {
                if (!equal(left.get(n), right.get(n))) {
                    return false;
                }
            }
            return true;
        }
        a = first(a);
        b = first(b);
        if (a instanceof GameData.ObjectEntry || b instanceof GameData.ObjectEntry) {
            return a == b;
        }
        return Objects.equals(a, b);
    }

    static Object add(Object a, Object b) {
        if (a instanceof String || b instanceof String) {
            return string(a) + string(b);
        }
        return integer(a) + integer(b);
    }

    static List<Object> list(Object v) {
        return v instanceof List ? new ArrayList<>((List<?>) v) : new ArrayList<>(Collections.singletonList(v));
    }

    static Object copy(Object v) {
        if (!(v instanceof List)) {
            return v;
        }
        List<Object> result = new ArrayList<>();
        for (Object item : (List<?>) v) {
            result.add(copy(item));
        }
        return result;
    }

    private static final class Function {

        final int id, args, locals;
        final byte[] text, code;
        final int[] externs;

        Function(int id, int args, int locals, byte[] text, int[] externs, byte[] code) {
            this.id = id;
            this.args = args;
            this.locals = locals;
            this.text = text;
            this.externs = externs;
            this.code = code;
        }

        String string(int offset) {
            if (offset >= text.length) {
                throw new IllegalStateException("Invalid Usecode string offset");
            }
            int end = offset;
            while (end < text.length && text[end] != 0) {
                end++;
            }
            return new String(text, offset, end - offset, StandardCharsets.ISO_8859_1);
        }
    }

    private static final class Frame {

        final Function fun;
        final Object caller;
        final Object[] locals;
        int ip, base, event;
        boolean initLoop;

        Frame(Function fun, Object caller, int event) {
            this.fun = fun;
            this.caller = caller;
            this.event = event;
            locals = new Object[fun.args + fun.locals];
            Arrays.fill(locals, 0);
        }

        int u8() {
            if (ip >= fun.code.length) {
                throw new IllegalStateException("Usecode instruction outside function");
            }
            return fun.code[ip++] & 255;
        }

        int u16() {
            return u8() | u8() << 8;
        }

        int s16() {
            return (short) u16();
        }

        void jump(int offset) {
            ip += offset;
            if (ip < 0 || ip >= fun.code.length) {
                throw new IllegalStateException("Invalid Usecode branch");
            }
        }
    }
}
