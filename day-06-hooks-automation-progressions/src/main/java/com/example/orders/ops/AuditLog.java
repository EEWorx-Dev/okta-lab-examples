package com.example.orders.ops;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Step 17: an append-only JSON Lines audit trail, one line per decision, flushed immediately so a crash
 * mid-run still leaves a record. It answers "what did the script do, to whom, when, and with which Okta request?"
 * (X-Okta-Request-Id and errorId let you find the same call in the System Log or in a support case).
 * It never contains the API token.
 */
public class AuditLog implements AutoCloseable {

    private final BufferedWriter out;
    private final Clock clock;
    private final String runId;
    private final String mode;

    public AuditLog(Path file, Clock clock, String runId, String mode) {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            this.out = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.clock = clock;
        this.runId = runId;
        this.mode = mode;
    }

    /** fields: row, login, action, and anything else worth keeping (null values are left out). */
    public synchronized void write(Map<String, Object> fields) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("ts", clock.instant().toString());
        line.put("run", runId);
        line.put("mode", mode);
        fields.forEach((k, v) -> { if (v != null) line.put(k, v); });
        try {
            out.write(toJson(line));
            out.newLine();
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String toJson(Map<String, Object> m) {
        StringBuilder b = new StringBuilder("{");
        m.forEach((k, v) -> {
            if (b.length() > 1) b.append(',');
            b.append('"').append(esc(k)).append("\":");
            if (v instanceof Number || v instanceof Boolean) b.append(v);
            else b.append('"').append(esc(String.valueOf(v))).append('"');
        });
        return b.append('}').toString();
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.toString();
    }

    @Override
    public void close() {
        try {
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
