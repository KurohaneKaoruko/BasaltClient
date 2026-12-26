package mc.basalt.client.worlddownload;

import java.nio.file.Path;

/** Paths never depend on an unchecked server name or registry identifier. */
public final class DownloadPaths {
    private DownloadPaths() { }

    public static String safeName(String name) {
        String safe = name.replaceAll("[^\\p{L}\\p{N} _-]", "_").strip();
        return safe.isEmpty() ? "World" : safe.substring(0, Math.min(48, safe.length()));
    }

    public static Path dimension(Path root, String id) {
        if (id.equals("minecraft:overworld")) return root;
        if (id.equals("minecraft:the_nether")) return root.resolve("DIM-1");
        if (id.equals("minecraft:the_end")) return root.resolve("DIM1");
        String[] parts = id.split(":", -1);
        if (parts.length != 2 || !parts[0].matches("[a-z0-9_.-]+") || parts[0].equals(".") || parts[0].equals("..")
                || !parts[1].matches("[a-z0-9_./-]+")) {
            throw new IllegalArgumentException("Invalid dimension identifier");
        }
        for (String segment : parts[1].split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("Invalid dimension path");
            }
        }
        return root.resolve("dimensions").resolve(parts[0]).resolve(parts[1]);
    }
}
