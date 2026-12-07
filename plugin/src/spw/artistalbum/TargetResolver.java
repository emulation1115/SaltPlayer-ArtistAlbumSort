package spw.artistalbum;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves the host's section sorter, reusing the previous lookup when it is still valid.
 *
 * <p>The feature scan parses every class of the host archives, which is the slowest part of
 * a cold start. The resolved result therefore lands in {@code target.cache} inside the plugin
 * directory, keyed by the archive identity (path, size, mtime): if the app was not updated we
 * re-validate the cached class by reflection and skip the scan entirely.</p>
 */
final class TargetResolver {
    private static final String CACHE_FILE = "target.cache";
    private static final String CACHE_VERSION = "v1";
    private static final char SEP = '|';

    private TargetResolver() {
    }

    /** Cached or freshly scanned target, {@code null} when the sorter cannot be located. */
    static Target resolve(String pluginPath) {
        Target cached = readCache(pluginPath);
        if (cached != null) {
            Log.i("target cache hit " + cached);
            return cached;
        }

        long started = System.nanoTime();
        Target found = new TargetFinder().find();
        long millis = (System.nanoTime() - started) / 1_000_000L;
        if (found == null) {
            Log.e("target resolution failed after " + millis + " ms", null);
            return null;
        }
        Log.i("target resolved in " + millis + " ms: " + found);
        writeCache(pluginPath, found);
        return found;
    }

    /**
     * 快速路径：先读 {@code target.cache}，未命中再试当前版本已知类名；绝不扫描归档。
     *
     * <p>命中时调用方可以同步安装 Hook（宿主启动几乎无额外耗时）；返回 {@code null}
     * 表示需要完整字节码扫描，应由后台守护线程异步执行，避免阻塞宿主启动。</p>
     */
    static Target tryFastResolve(String pluginPath) {
        Target cached = readCache(pluginPath);
        if (cached != null) {
            Log.i("target fast path cache hit " + cached);
            return cached;
        }
        Target known = new TargetFinder().tryKnown();
        if (known != null) {
            Log.i("target fast path known class hit " + known);
            return known;
        }
        Log.i("target fast path miss, full scan required");
        return null;
    }

    private static Target readCache(String pluginPath) {
        File file = cacheFile(pluginPath);
        if (file == null || !file.isFile()) return null;
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            if (lines.isEmpty()) return null;
            String line = lines.get(0);
            if (!line.startsWith(CACHE_VERSION + SEP)) return null;

            List<String> parts = split(line, SEP);
            if (parts.size() < 6) return null;
            File jar = new File(parts.get(1));
            long size = Long.parseLong(parts.get(2));
            long mtime = Long.parseLong(parts.get(3));
            if (!jar.isFile() || jar.length() != size || jar.lastModified() != mtime) {
                Log.i("target cache stale (archive changed): " + jar);
                return null;
            }

            String className = parts.get(4);
            Class<?> type = Class.forName(className, false, TargetResolver.class.getClassLoader());
            Map<String, List<String>> expected = parseMethods(parts.get(5));
            Map<String, List<String>> actual = TargetFinder.sorterMethods(type);
            for (Map.Entry<String, List<String>> entry : expected.entrySet()) {
                List<String> params = actual.get(entry.getKey());
                if (params == null || !params.equals(entry.getValue())) {
                    Log.i("target cache stale (signature changed): " + className + "#" + entry.getKey());
                    return null;
                }
            }
            return new Target(className, expected, jar.getAbsolutePath());
        } catch (Throwable t) {
            Log.i("target cache unreadable, rescanning: " + t);
            return null;
        }
    }

    private static void writeCache(String pluginPath, Target target) {
        File file = cacheFile(pluginPath);
        if (file == null || target.jarPath == null) return;
        File jar = new File(target.jarPath);
        try {
            StringBuilder sb = new StringBuilder(128);
            sb.append(CACHE_VERSION).append(SEP)
                    .append(jar.getAbsolutePath()).append(SEP)
                    .append(jar.length()).append(SEP)
                    .append(jar.lastModified()).append(SEP)
                    .append(target.className).append(SEP);
            boolean first = true;
            for (Map.Entry<String, List<String>> entry : target.methods.entrySet()) {
                if (!first) sb.append(';');
                first = false;
                sb.append(entry.getKey()).append('=').append(String.join(",", entry.getValue()));
            }
            sb.append('\n');

            File temp = new File(file.getAbsolutePath() + ".tmp");
            Files.write(temp.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            Path from = temp.toPath();
            Path to = file.toPath();
            try {
                Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveFailed) {
                Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(from);
            }
            Log.i("target cache written: " + file);
        } catch (Throwable t) {
            Log.e("cannot write target cache", t);
        }
    }

    private static File cacheFile(String pluginPath) {
        if (pluginPath == null || pluginPath.isEmpty()) return null;
        return new File(pluginPath, CACHE_FILE);
    }

    private static Map<String, List<String>> parseMethods(String text) {
        Map<String, List<String>> methods = new LinkedHashMap<>();
        for (String entry : text.split(";")) {
            if (entry.isEmpty()) continue;
            int equals = entry.indexOf('=');
            if (equals <= 0) continue;
            List<String> params = new ArrayList<>();
            for (String param : entry.substring(equals + 1).split(",")) {
                if (!param.isEmpty()) params.add(param);
            }
            methods.put(entry.substring(0, equals), params);
        }
        return methods;
    }

    private static List<String> split(String line, char separator) {
        List<String> parts = new ArrayList<>(8);
        int start = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == separator) {
                parts.add(line.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(line.substring(start));
        return parts;
    }
}
