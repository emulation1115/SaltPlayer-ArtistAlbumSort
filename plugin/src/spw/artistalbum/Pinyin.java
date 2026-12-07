package spw.artistalbum;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Pinyin ordering that matches the app: uses the host's own {@code StringUtilKt.getPinyin}
 * when it can be found (so Chinese titles/albums sort like the rest of the app), and falls
 * back to a plain lower-cased comparison if the host helper is unavailable.
 *
 * <p>The cache is a bounded access-ordered LRU (100 000 entries) instead of the old
 * clear-everything-at-20k behaviour, so a huge library warmed up once stays warm.</p>
 */
final class Pinyin {
    /** Hard cap of the translation cache; the eldest entry is evicted when exceeded. */
    static final int CACHE_LIMIT = 100_000;

    private static final Map<String, String> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(1024, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > CACHE_LIMIT;
                }
            });
    private static volatile Method host;
    private static volatile boolean resolved;
    /** Test-only replacement for the host translator (offline tests have no host classes). */
    private static volatile Function<String, String> converter;

    private Pinyin() {
    }

    static String norm(String text) {
        if (text == null || text.isEmpty()) return "";
        String cached = CACHE.get(text);
        if (cached != null) return cached;
        String value = text;
        Function<String, String> fn = converter;
        if (fn != null) {
            try {
                String converted = fn.apply(text);
                if (converted != null) value = converted;
            } catch (Throwable ignored) {
            }
        } else {
            Method method = host();
            if (method != null) {
                try {
                    Object result = method.invoke(null, text);
                    if (result instanceof String) value = (String) result;
                } catch (Throwable ignored) {
                }
            }
        }
        value = value.toLowerCase(Locale.ROOT).trim();
        CACHE.put(text, value);
        return value;
    }

    /**
     * Test-only injection point: install a stand-in translator, or pass {@code null} to
     * restore the host lookup. Every call also clears the cache so both the injected and the
     * restored translation are observed immediately.
     */
    static void setConverterForTest(Function<String, String> fn) {
        synchronized (Pinyin.class) {
            converter = fn;
            host = null;
            resolved = false;
            CACHE.clear();
        }
    }

    private static Method host() {
        if (!resolved) {
            synchronized (Pinyin.class) {
                if (!resolved) {
                    try {
                        Class<?> type = Class.forName("com.xuncorp.voxzen.util.StringUtilKt");
                        host = type.getMethod("getPinyin", String.class);
                        Log.i("host pinyin helper: " + host);
                    } catch (Throwable t) {
                        Log.i("host pinyin helper unavailable, fallback compare");
                    }
                    resolved = true;
                }
            }
        }
        return host;
    }
}
