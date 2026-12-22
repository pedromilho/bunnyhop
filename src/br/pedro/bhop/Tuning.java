package br.pedro.bhop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Speeds in Source units per second. The controller converts them to each player's run speed. */
record Tuning(double accelerate, double airAccelerate, double friction, double stopSpeed,
              double airCap, double speedLimit) {
    static final Tuning DEFAULT = new Tuning(5, 10, 4, 75, 30, 1000);

    static Tuning load(Path directory) throws IOException {
        Path path = directory.resolve("physics.properties");
        var values = new Properties();
        if (Files.notExists(path)) {
            Files.createDirectories(directory);
            values.setProperty("sv_accelerate", Double.toString(DEFAULT.accelerate));
            values.setProperty("sv_airaccelerate", Double.toString(DEFAULT.airAccelerate));
            values.setProperty("sv_friction", Double.toString(DEFAULT.friction));
            values.setProperty("sv_stopspeed", Double.toString(DEFAULT.stopSpeed));
            values.setProperty("air_wish_cap", Double.toString(DEFAULT.airCap));
            values.setProperty("bhop_speed_limit", Double.toString(DEFAULT.speedLimit));
            try (var out = Files.newOutputStream(path, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                values.store(out, "BunnyHop movement. Speeds in u/s. Restart the world to apply changes.");
            }
            return DEFAULT;
        }
        try (var in = Files.newInputStream(path)) { values.load(in); }
        return new Tuning(value(values, "sv_accelerate", DEFAULT.accelerate, 0, 100),
                value(values, "sv_airaccelerate", DEFAULT.airAccelerate, 0, 1000),
                value(values, "sv_friction", DEFAULT.friction, 0, 30),
                value(values, "sv_stopspeed", DEFAULT.stopSpeed, 0, 250),
                value(values, "air_wish_cap", DEFAULT.airCap, 0, 250),
                value(values, "bhop_speed_limit", DEFAULT.speedLimit, 250, 4000));
    }

    private static double value(Properties p, String key, double fallback, double min, double max) {
        if (!p.containsKey(key)) return fallback;
        double v = Double.parseDouble(p.getProperty(key));
        if (!Double.isFinite(v) || v < min || v > max)
            throw new IllegalArgumentException(key + " must be in [" + min + ", " + max + "]");
        return v;
    }
}
