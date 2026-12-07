package spw.artistalbum;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Finds the archives that make up the host application (the app jar is disguised as a .dll). */
final class JarLocator {
    private JarLocator() {
    }

    static List<File> findJars() {
        Set<File> candidates = new LinkedHashSet<>();
        String classPath = System.getProperty("java.class.path", "");
        for (String part : classPath.split(File.pathSeparator)) {
            if (!part.isBlank()) candidates.add(new File(part));
        }
        try {
            String appPath = System.getProperty("jpackage.app-path");
            if (appPath != null && !appPath.isEmpty()) {
                File appDir = new File(appPath).getParentFile();
                if (appDir != null && appDir.isDirectory()) {
                    File[] files = appDir.listFiles();
                    if (files != null) {
                        for (File file : files) {
                            String lower = file.getName().toLowerCase(Locale.ROOT);
                            if (lower.endsWith(".cfg")) {
                                for (String entry : readClassPath(file, appDir)) candidates.add(new File(entry));
                            }
                        }
                        for (File file : files) {
                            if (file.isFile() && file.length() > 1_000_000) candidates.add(file);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.e("jar discovery failed", t);
        }

        List<File> jars = new ArrayList<>();
        for (File file : candidates) {
            if (file == null || !file.isFile() || file.length() < 10_000) continue;
            if (isZip(file)) jars.add(file);
        }
        jars.sort(Comparator.comparingLong(File::length).reversed());
        return jars;
    }

    private static boolean isZip(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] head = new byte[4];
            if (in.read(head) < 4) return false;
            return head[0] == 'P' && head[1] == 'K';
        } catch (Throwable t) {
            return false;
        }
    }

    private static List<String> readClassPath(File cfg, File appDir) {
        List<String> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(cfg.toPath(), StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("app.classpath=")) continue;
                String value = trimmed.substring("app.classpath=".length());
                for (String entry : value.split(";")) {
                    String path = entry.trim()
                            .replace("$APPDIR", appDir.getAbsolutePath())
                            .replace("${APPDIR}", appDir.getAbsolutePath())
                            .replace("$ROOTDIR", appDir.getParent());
                    if (!path.isEmpty()) out.add(path);
                }
            }
        } catch (Throwable t) {
            Log.e("cannot read " + cfg, t);
        }
        return out;
    }
}
