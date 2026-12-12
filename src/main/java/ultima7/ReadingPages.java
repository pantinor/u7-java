package ultima7;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

final class ReadingPages {

    static List<String> paginate(String text, double width, int lines, ToDoubleFunction<String> measure) {
        if (width <= 0 || lines <= 0) {
            throw new IllegalArgumentException("Invalid reading page dimensions");
        }
        List<String> result = new ArrayList<>(), page = new ArrayList<>();
        String[] sections = text.replace('@', '"').replace("\r", "").replace('~', '\n').split("\\*", -1);
        for (int section = 0; section < sections.length; section++) {
            if (section == sections.length - 1 && section > 0 && sections[section].isEmpty()) {
                break;
            }
            for (String paragraph : sections[section].split("\n", -1)) {
                String line = "";
                for (String word : paragraph.trim().split("\\s+")) {
                    if (word.isEmpty()) {
                        continue;
                    }
                    String candidate = line.isEmpty() ? word : line + " " + word;
                    if (!line.isEmpty() && measure.applyAsDouble(candidate) > width) {
                        addLine(result, page, line, lines);
                        line = "";
                    }
                    while (measure.applyAsDouble(word) > width && word.length() > 1) {
                        int end = 1;
                        while (end < word.length() && measure.applyAsDouble(word.substring(0, end + 1)) <= width) {
                            end++;
                        }
                        addLine(result, page, word.substring(0, end), lines);
                        word = word.substring(end);
                    }
                    line = line.isEmpty() ? word : line + " " + word;
                }
                addLine(result, page, line, lines);
            }
            if (section < sections.length - 1 && !page.isEmpty()) {
                result.add(String.join("\n", page));
                page.clear();
            }
        }
        if (!page.isEmpty()) {
            result.add(String.join("\n", page));
        }
        if (result.isEmpty()) {
            result.add("");
        }
        return result;
    }

    private static void addLine(List<String> pages, List<String> page, String line, int lines) {
        page.add(line);
        if (page.size() == lines) {
            pages.add(String.join("\n", page));
            page.clear();
        }
    }
}
