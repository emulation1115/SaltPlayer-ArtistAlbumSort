package spw.artistalbum;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds the host's section-sorting helper.
 *
 * <p>First tries the class/method names seen in the current build, then falls back to scanning
 * the application archives for a {@code static Map m(List, <enum>)} method that references the
 * host's pinyin grouping helper. This keeps the plugin working across app updates even though
 * the obfuscated names change.</p>
 */
final class TargetFinder {
    private static final String[] KNOWN_CLASSES = {"androidx.compose.ui.\u048C"};
    private static final int MAX_ENTRY = 4 * 1024 * 1024;

    /** 完整定位：先试当前版本已知类名，未命中再扫描宿主归档。 */
    Target find() {
        Target known = tryKnown();
        if (known != null) return known;
        Target scanned = scan();
        if (scanned != null) return scanned;
        Log.e("no sorting helper found", null);
        return null;
    }

    /**
     * 快速路径：只试当前版本已知类名，不扫描任何归档。
     *
     * <p>返回 {@code null} 表示需要走完整扫描（通常由启动线程异步执行，避免阻塞宿主启动）。</p>
     */
    Target tryKnown() {
        for (String className : KNOWN_CLASSES) {
            Class<?> type = load(className);
            if (type == null) continue;
            Map<String, List<String>> methods = sorterMethods(type);
            if (!methods.isEmpty()) {
                Log.i("known class matched: " + className + " " + methods.keySet());
                return new Target(className, methods);
            }
        }
        return null;
    }

    private static Class<?> load(String className) {
        try {
            return Class.forName(className, false, TargetFinder.class.getClassLoader());
        } catch (Throwable t) {
            return null;
        }
    }

    /** Static sorter methods of {@code type}: {@code static Map m(List, <enum>)}. */
    static Map<String, List<String>> sorterMethods(Class<?> type) {
        Map<String, List<String>> out = new LinkedHashMap<>(2);
        try {
            for (Method method : type.getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers())) continue;
                if (method.getParameterCount() != 2) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params[0] != List.class) continue;
                if (!params[1].isEnum()) continue;
                if (method.getReturnType() != Map.class) continue;
                List<String> parameterTypes = new ArrayList<>(2);
                for (Class<?> param : params) parameterTypes.add(param.getName());
                out.put(method.getName(), parameterTypes);
            }
        } catch (Throwable t) {
            Log.e("reflection on " + type.getName() + " failed", t);
        }
        return out;
    }

    private Target scan() {
        List<File> jars = JarLocator.findJars();
        Log.i("scanning " + jars.size() + " archive(s): " + jars);
        for (File jar : jars) {
            Target target = scanArchive(jar, true);
            if (target != null) return target;
        }
        for (File jar : jars) {
            Target target = scanArchive(jar, false);
            if (target != null) return target;
        }
        return null;
    }

    private Target scanArchive(File jar, boolean composeOnly) {
        try (ZipFile zip = new ZipFile(jar)) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String entryName = entry.getName();
                if (!entryName.endsWith(".class")) continue;
                if (entryName.startsWith("META-INF/")) continue;
                if (entryName.contains("module-info")) continue;
                if (composeOnly && !entryName.startsWith("androidx/compose/ui/")) continue;
                if (entry.getSize() > MAX_ENTRY) continue;

                byte[] data = read(zip, entry, MAX_ENTRY);
                if (data == null) continue;
                ClassParser parser = ClassParser.parse(data);
                if (parser == null || parser.name == null) continue;
                if (!parser.referencesPinyinHelper()) continue;
                if (!parser.hasSorterMethod()) continue;

                String binaryName = parser.name.replace('/', '.');
                Class<?> type = load(binaryName);
                if (type == null) continue;
                Map<String, List<String>> verified = sorterMethods(type);
                if (verified.isEmpty()) continue;

                Log.i("scanned target " + binaryName + " " + verified.keySet() + " in " + jar.getName());
                return new Target(binaryName, verified, jar.getAbsolutePath());
            }
        } catch (Throwable t) {
            Log.e("scan failed for " + jar, t);
        }
        return null;
    }

    private static byte[] read(ZipFile zip, ZipEntry entry, int limit) {
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readNBytes(limit);
        } catch (Throwable t) {
            return null;
        }
    }
}
