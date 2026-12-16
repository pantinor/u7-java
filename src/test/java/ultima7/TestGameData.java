package ultima7;

import java.nio.file.Files;
import org.testng.SkipException;

final class TestGameData {
    static String directory() {
        if (!Files.isDirectory(GameDataLoader.STATIC_DIR)) {
            throw new SkipException("Original game data required at " + GameDataLoader.STATIC_DIR);
        }
        return GameDataLoader.STATIC_DIR.toString();
    }
}
