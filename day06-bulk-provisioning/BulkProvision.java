// Day 6 - Lab 6.4 (Java 17+, JDK only): idempotent CSV provisioning with 429/5xx retry.
//   export OKTA_DOMAIN=https://{yourOktaDomain} OKTA_TOKEN=... [OKTA_AUTH_SCHEME=SSWS] GROUP_ID=...
//   java BulkProvision.java new-hires.csv [--activate]
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BulkProvision {
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final String ORG = System.getenv("OKTA_DOMAIN");
    static final String AUTH = System.getenv().getOrDefault("OKTA_AUTH_SCHEME", "Bearer") + " " + System.getenv("OKTA_TOKEN");
    static final int MAX_ATTEMPTS = 5;

    record Result(int status, String body) {}

    static Result call(String method, String path, String json) throws Exception {
        for (int attempt = 1; ; attempt++) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(ORG + path))
                .header("Authorization", AUTH).header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
            HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
            int s = r.statusCode();
            if (s == 429 || s >= 500) {
                if (attempt >= MAX_ATTEMPTS) throw new IllegalStateException(method + " " + path + ": gave up, HTTP " + s);
                long waitMs = (long) Math.pow(2, attempt) * 250;
                String reset = r.headers().firstValue("x-rate-limit-reset").orElse(null);  // UTC epoch seconds
                if (s == 429 && reset != null) waitMs = Math.max(0, Long.parseLong(reset) * 1000 - System.currentTimeMillis());
                waitMs += ThreadLocalRandom.current().nextInt(500);                          // jitter
                System.err.printf("  HTTP %d on %s %s -> retry %d in %d ms%n", s, method, path, attempt, waitMs);
                Thread.sleep(waitMs);
                continue;
            }
            return new Result(s, r.body());
        }
    }

    static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    static String esc(String v) { return v.replace("\\", "\\\\").replace("\"", "\\\""); }

    public static void main(String[] args) throws Exception {
        List<String> lines = Files.readAllLines(Path.of(args.length > 0 ? args[0] : "new-hires.csv"));
        boolean activate = List.of(args).contains("--activate");
        String groupId = System.getenv("GROUP_ID");
        // Shared training org: LAB_PREFIX=jd makes login/email jd-asha.rao@... and costCenter jd-SALES.
        String prefix = System.getenv().getOrDefault("LAB_PREFIX", "").trim();
        String[] cols = lines.get(0).split(",");
        int created = 0, existing = 0, failed = 0;
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] v = line.split(",");
            List<String> pairs = new ArrayList<>();
            String login = null;
            for (int i = 0; i < cols.length; i++) {
                String col = cols[i].trim(), val = v[i].trim();
                if (!prefix.isEmpty() && List.of("login", "email", "costCenter").contains(col) && !val.startsWith(prefix + "-")) val = prefix + "-" + val;
                pairs.add("\"" + col + "\":\"" + esc(val) + "\"");
                if (col.equals("login")) login = val;
            }
            try {
                Result get = call("GET", "/api/v1/users/" + URLEncoder.encode(login, StandardCharsets.UTF_8), null);
                String id;
                if (get.status() == 200) {
                    id = field(get.body(), "id"); existing++;
                    System.out.println("= exists   " + login + " (" + id + ")");
                } else if (get.status() == 404) {
                    Result post = call("POST", "/api/v1/users?activate=" + activate, "{\"profile\":{" + String.join(",", pairs) + "}}");
                    if (post.status() != 200) throw new IllegalStateException("create: HTTP " + post.status() + " "
                        + field(post.body(), "errorCode") + " " + field(post.body(), "errorSummary") + " errorId=" + field(post.body(), "errorId"));
                    id = field(post.body(), "id"); created++;
                    System.out.println("+ created  " + login + " (" + id + ", " + field(post.body(), "status") + ")");
                } else {
                    throw new IllegalStateException("lookup: HTTP " + get.status() + " " + field(get.body(), "errorCode") + " errorId=" + field(get.body(), "errorId"));
                }
                if (groupId != null) {
                    Result put = call("PUT", "/api/v1/groups/" + groupId + "/users/" + id, null);
                    if (put.status() != 204) throw new IllegalStateException("group add: HTTP " + put.status());
                }
            } catch (Exception e) {
                failed++;
                System.err.println("! failed   " + login + ": " + e.getMessage());
            }
        }
        System.out.printf("Summary: created=%d existing=%d failed=%d%n", created, existing, failed);
    }
}
