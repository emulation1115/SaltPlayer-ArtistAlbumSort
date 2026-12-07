package spw.artistalbum;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Tiny logger: stderr + <plugin dir>/artistalbum.log (plugin dir is writable). */
final class Log {
    private static final long MAX_BYTES = 512L * 1024L;
    private static volatile File file;

    static void init(String pluginPath) {
        try {
            if (pluginPath != null && !pluginPath.isEmpty()) {
                file = new File(pluginPath, "artistalbum.log");
            }
        } catch (Throwable ignored) {
        }
    }

    static synchronized void w(String lvl, String msg, Throwable t) {
        String line = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                + " " + lvl + " " + msg;
        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            line = line + "\n" + sw;
        }
        System.err.println("[artistalbum] " + line);
        File f = file;
        if (f == null) return;
        rotate(f);
        try (FileOutputStream fos = new FileOutputStream(f, true)) {
            fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    /** Keeps one previous log: once the file passes the cap it becomes {@code artistalbum.log.1}. */
    private static void rotate(File f) {
        try {
            if (!f.isFile() || f.length() < MAX_BYTES) return;
            File previous = new File(f.getAbsolutePath() + ".1");
            if (previous.exists() && !previous.delete()) return;
            if (!f.renameTo(previous)) return;
        } catch (Throwable ignored) {
        }
    }

    /** Absolute path of the log file, empty when logging was never initialised. */
    static String path() {
        File f = file;
        return f == null ? "" : f.getAbsolutePath();
    }

    /** The log file when it exists, otherwise its plugin directory when that exists. */
    static File fileOrDirectory() {
        File f = file;
        if (f == null) return null;
        if (f.exists()) return f;
        File parent = f.getParentFile();
        return parent != null && parent.exists() ? parent : null;
    }

    static void i(String m) { w("I", m, null); }

    static void e(String m, Throwable t) { w("E", m, t); }
}
