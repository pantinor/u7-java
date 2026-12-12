package ultima7;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;

public class SaveGameTest {
    private static SaveGame capture(boolean cyclic) throws Exception {
        CollisionTestWorld map = new CollisionTestWorld();
        map.shape(1, false, false, 1, 1, 4);
        ObjectEntry hero = map.object(1, 5, 5, 0);
        hero.npc = new NpcLoader.Npc(0, "Avatar", 5, 5, 0, 1, 0, true, false, 0, 15);
        GameData game = new GameData();
        game.regions[0][0] = map.regions[0][0];
        UsecodeWorld world = new UsecodeWorld(map.regions, map.records);
        NpcSimulation sim = new NpcSimulation(map.collision, NpcSchedules.read(new byte[]{1,0,0,0,0,0}), world);
        UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(UsecodeTest.function(1,0,0,"",new int[0],0x25)),
                game.flags, world, map.collision, (actor, session) -> fail(), line -> fail());
        if (cyclic) hero.contents.add(hero);
        return SaveGame.capture(game, world, sim, scripts, "Britannia", new byte[]{1,2,3});
    }

    @Test(expectedExceptions = IllegalArgumentException.class)
    public void rejectsInventoryCycles() throws Exception {
        capture(true);
    }

    @Test
    public void replacesOnlyAfterSuccessfulWrite() throws Exception {
        Path directory = Files.createTempDirectory("u7-archive");
        Path path = directory.resolve("test.u7save");
        try {
            SaveGame save = capture(false);
            save.write(path);
            save.metadata.name = "Trinsic";
            save.write(path);
            assertEquals(SaveGame.preview(path), new byte[]{1,2,3});
            try {
                new SaveGame().write(path);
                fail("An incomplete snapshot should not replace a save");
            } catch (IOException expected) {
                assertEquals(SaveGame.read(path).metadata.name, "Trinsic");
            }
            try (java.util.stream.Stream<Path> entries = Files.list(directory)) {
                assertEquals(entries.count(), 1L);
            }
            Files.write(path, new byte[]{1, 2, 3});
            try {
                SaveGame.read(path);
                fail("Corrupt archive should not load");
            } catch (IOException expected) {
                assertTrue(Files.exists(path));
            }
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(directory);
        }
    }
}
