package spw.artistalbum;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The app-internal sort helper: class name + the static sorter methods with their parameter types. */
final class Target {
    final String className;
    final Map<String, List<String>> methods;
    /** Archive the helper was found in, or {@code null} when it came from a known class name. */
    final String jarPath;

    Target(String className, Map<String, List<String>> methods) {
        this(className, methods, null);
    }

    Target(String className, Map<String, List<String>> methods, String jarPath) {
        this.className = className;
        this.methods = Collections.unmodifiableMap(new LinkedHashMap<>(methods));
        this.jarPath = jarPath;
    }

    @Override
    public String toString() {
        return className + methods.keySet() + (jarPath == null ? "" : " in " + jarPath);
    }
}
