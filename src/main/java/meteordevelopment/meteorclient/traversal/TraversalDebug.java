/*
 * High-speed traversal controller - debug telemetry.
 * Off by default. Enable with JVM property -Dtraversal.debug=true or env TRAVERSAL_DEBUG=1.
 * Optional file override: -Dtraversal.debug.file=/path/to/file.jsonl
 */
package meteordevelopment.meteorclient.traversal;

import meteordevelopment.meteorclient.MeteorClient;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.Instant;
import java.util.Locale;

public final class TraversalDebug {
    public static final boolean ENABLED;
    private static final String FILE_OVERRIDE;

    static {
        boolean en = false;
        String prop = System.getProperty("traversal.debug");
        if (prop != null) en = prop.equalsIgnoreCase("true") || prop.equals("1") || prop.equalsIgnoreCase("on");
        else {
            String env = System.getenv("TRAVERSAL_DEBUG");
            if (env != null) en = env.equalsIgnoreCase("true") || env.equals("1") || env.equalsIgnoreCase("on");
        }
        ENABLED = en;
        FILE_OVERRIDE = System.getProperty("traversal.debug.file");
    }

    private BufferedWriter writer;
    private boolean failed;
    private final StringBuilder sb = new StringBuilder(512);
    private long lines;

    public static boolean enabled() {
        return ENABLED;
    }

    public static String defaultFile() {
        if (FILE_OVERRIDE != null && !FILE_OVERRIDE.isEmpty()) return FILE_OVERRIDE;
        return new File(MeteorClient.FOLDER, "traversal-telemetry.jsonl").getAbsolutePath();
    }

    public synchronized void open() {
        if (!ENABLED || writer != null || failed) return;
        try {
            File f = new File(defaultFile());
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            writer = new BufferedWriter(new FileWriter(f, true));
            info("telemetry file " + f.getAbsolutePath());
        } catch (Throwable t) {
            failed = true;
            info("failed to open telemetry file: " + t);
        }
    }

    public synchronized boolean isOpen() {
        return writer != null;
    }

    public void info(String msg) {
        if (!ENABLED) return;
        MeteorClient.LOG.info("[Traversal] " + msg);
    }

    private static String esc(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder(s.length() + 8);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        b.append('"');
        return b.toString();
    }

    /** Start a JSON object line with the given event type. */
    public synchronized void begin(String type) {
        if (!ENABLED || writer == null) return;
        sb.setLength(0);
        sb.append('{');
        kv("type", type);
        kv("t", System.currentTimeMillis());
        kv("iso", Instant.now().toString());
    }

    public synchronized void kv(String key, String value) {
        if (!ENABLED || writer == null) return;
        if (sb.length() > 1) sb.append(',');
        sb.append(esc(key)).append(':').append(esc(value));
    }

    public synchronized void kv(String key, boolean value) {
        if (!ENABLED || writer == null) return;
        if (sb.length() > 1) sb.append(',');
        sb.append(esc(key)).append(':').append(value);
    }

    public synchronized void kv(String key, long value) {
        if (!ENABLED || writer == null) return;
        if (sb.length() > 1) sb.append(',');
        sb.append(esc(key)).append(':').append(value);
    }

    public synchronized void kv(String key, double value) {
        if (!ENABLED || writer == null) return;
        if (sb.length() > 1) sb.append(',');
        sb.append(esc(key)).append(':');
        if (Double.isNaN(value) || Double.isInfinite(value)) sb.append("null");
        else sb.append(String.format(Locale.ROOT, "%.6f", value));
    }

    /** Insert a pre-formatted JSON value under key. */
    public synchronized void raw(String key, String json) {
        if (!ENABLED || writer == null) return;
        if (sb.length() > 1) sb.append(',');
        sb.append(esc(key)).append(':').append(json);
    }

    public synchronized void end() {
        if (!ENABLED || writer == null) return;
        sb.append("}\n");
        try {
            writer.write(sb.toString());
            writer.flush();
            lines++;
        } catch (IOException e) {
            failed = true;
        }
        sb.setLength(0);
    }

    /** Convenience: single line event with a few fields. */
    public synchronized void event(String type, String k1, Object v1) {
        if (!ENABLED || writer == null) return;
        begin(type);
        put(k1, v1);
        end();
    }

    public synchronized void event(String type, String k1, Object v1, String k2, Object v2) {
        if (!ENABLED || writer == null) return;
        begin(type);
        put(k1, v1);
        put(k2, v2);
        end();
    }

    public synchronized void event(String type, String k1, Object v1, String k2, Object v2, String k3, Object v3) {
        if (!ENABLED || writer == null) return;
        begin(type);
        put(k1, v1);
        put(k2, v2);
        put(k3, v3);
        end();
    }

    private void put(String k, Object v) {
        if (v instanceof Number n) kv(k, n.doubleValue());
        else if (v instanceof Boolean b) kv(k, b);
        else if (v == null) raw(k, "null");
        else kv(k, String.valueOf(v));
    }

    public synchronized long lineCount() {
        return lines;
    }

    public synchronized void close() {
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (IOException ignored) {
            }
            writer = null;
        }
    }
}
