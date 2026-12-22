package br.pedro.bhop;

import br.pedro.bhop.BunnyHop.Options;
import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;
import java.util.UUID;

final class PlayerSettings {
    private final Path folder;

    PlayerSettings(Path pluginData) {
        folder = pluginData.resolve("players");
    }

    private Path path(UUID id) {
        return folder.resolve(id + ".properties");
    }

    Options load(UUID id) throws IOException {
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(path(id))) {
            p.load(in);
        } catch (NoSuchFileException e) {
            return Options.DEFAULT;
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid player settings", e);
        }
        // Ignore retired jump preferences in existing profiles.
        return new Options(flag(p, "enabled"), flag(p, "strafe"), flag(p, "meter"));
    }

    private static boolean flag(Properties p, String key) throws IOException {
        return switch (p.getProperty(key, "")) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IOException("Invalid BunnyHop preference: " + key);
        };
    }

    void save(UUID id, Options options) throws IOException {
        Files.createDirectories(folder);
        Path temp = Files.createTempFile(folder, id.toString(), ".tmp");
        try {
            Files.writeString(temp, "enabled=" + options.enabled() + "\nstrafe=" + options.strafe() +
                    "\nmeter=" + options.meter() + "\n");
            try {
                Files.move(temp, path(id), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path(id), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
