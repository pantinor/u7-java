package editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Only direct children of the project's maps directory are writable. */
final class MapStore {
    private final Path root, assets;

    MapStore(Path project, Path assets) throws IOException {
        root = project.toRealPath().resolve("maps");
        this.assets = assets.toRealPath();
        check(root);
    }

    private void check(Path path) throws IOException {
        if (path.startsWith(assets) || (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                && (Files.isSymbolicLink(path) || !path.toRealPath().equals(path)))) {
            throw new IOException("Unsafe map destination " + path);
        }
    }

    Path folder(String name, boolean create) throws IOException {
        if (!name.matches("[A-Za-z0-9 _-]{1,60}") || !name.equals(name.trim())) {
            throw new IOException("Invalid map name");
        }
        check(root);
        Path folder = root.resolve(name);
        check(folder);
        if (create) {
            Files.createDirectories(root);
            Files.createDirectory(folder);
        }
        return folder;
    }

    void save(String name, ChunkMap terrain, FixedLayer objects, byte[] initial) throws IOException {
        Path folder = folder(name, false);
        Files.createDirectories(folder);
        check(folder);
        for (int i = 0; i < FixedLayer.REGIONS; i++) {
            replace(folder.resolve(FixedLayer.file(i)), objects.encode(i));
        }
        if (initial != null) replace(folder.resolve("INITGAME.DAT"), initial);
        terrain.save(folder);
    }

    // Replace the directory entry, never write through a link to an asset.
    static void replace(Path file, byte[] data) throws IOException {
        Path temp = Files.createTempFile(file.getParent(), "map", ".tmp");
        try {
            Files.write(temp, data);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
