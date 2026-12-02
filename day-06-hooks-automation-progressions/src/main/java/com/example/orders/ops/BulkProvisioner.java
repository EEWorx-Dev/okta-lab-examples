package com.example.orders.ops;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;

/**
 * Step 17: provision a CSV of new hires into Okta and a group (Lab 6.4): IDEMPOTENT, RATE-LIMIT SAFE, AUDITABLE.
 *
 * <pre>
 * for each row:  GET /api/v1/users/{login}          200 -> "exists" (never overwrite)   404 -> create
 *                POST /api/v1/users?activate=false   (only with --apply)  -> STAGED user, no activation email
 *                PUT  /api/v1/groups/{gid}/users/{id} (only with --apply) -> idempotent: 204 every time
 * </pre>
 *
 * <ul>
 *   <li><b>Idempotent</b>: the login is the key. A re-run finds every user and creates nothing; adding a user
 *       to a group they're already in is a no-op. So a run that died halfway can simply be started again.</li>
 *   <li><b>Dry run by default</b>: without --apply only the GET lookups run, and the plan is printed and
 *       audited ("would-create"). Point --okta-domain at ../mock-okta (http://localhost:9000) to rehearse writes.</li>
 *   <li><b>Rate limits</b>: every call goes through RateLimitedOkta.</li>
 *   <li><b>One bad row doesn't stop the run</b>: errors are reported with Okta's errorCode and errorId.</li>
 * </ul>
 */
public class BulkProvisioner {

    public record Options(boolean apply, boolean activate, String groupId, String prefix) {
    }

    public record Summary(int rows, int created, int wouldCreate, int existing, int groupAdds, int failed, int retries) {
        @Override
        public String toString() {
            return "rows=%d created=%d would-create=%d existing=%d group-adds=%d failed=%d retries=%d"
                .formatted(rows, created, wouldCreate, existing, groupAdds, failed, retries);
        }
    }

    private final RateLimitedOkta okta;
    private final AuditLog audit;
    private final Options opt;
    private final java.io.PrintStream out;

    public BulkProvisioner(RateLimitedOkta okta, AuditLog audit, Options opt, java.io.PrintStream out) {
        this.okta = okta;
        this.audit = audit;
        this.opt = opt;
        this.out = out;
    }

    /** CSV with a header row; LAB_PREFIX makes login/email "{px}-..." and costCenter "{px}-SALES" (shared org). */
    public static List<Map<String, String>> readCsv(Path csv, String prefix) throws IOException {
        List<String> lines = Files.readAllLines(csv, StandardCharsets.UTF_8).stream()
            .filter(l -> !l.isBlank() && !l.startsWith("#")).toList();
        String[] cols = lines.get(0).split(",");
        List<Map<String, String>> rows = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] v = line.split(",", -1);
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < cols.length; i++) {
                String col = cols[i].trim();
                String val = i < v.length ? v[i].trim() : "";
                boolean prefixed = List.of("login", "email", "costCenter").contains(col);
                if (prefix != null && !prefix.isBlank() && prefixed && !val.startsWith(prefix + "-")) val = prefix + "-" + val;
                row.put(col, val);
            }
            rows.add(row);
        }
        return rows;
    }

    public Summary run(List<Map<String, String>> rows) {
        int n = 0, created = 0, would = 0, existing = 0, groupAdds = 0, failed = 0;
        for (Map<String, String> profile : rows) {
            n++;
            String login = profile.get("login");
            try {
                RateLimitedOkta.Result get = okta.call(HttpMethod.GET, "/api/v1/users/" + URLEncoder.encode(login, StandardCharsets.UTF_8), null);
                String id;
                if (get.status() == 200) {
                    id = get.str("id");
                    existing++;
                    report(n, login, "exists", id, get, "= exists       " + login + " (" + id + ", " + get.str("status") + ")");
                } else if (get.status() == 404) {
                    if (!opt.apply()) {
                        would++;
                        report(n, login, "would-create", null, get, "+ would create " + login + (opt.groupId() == null ? "" : " and add to " + opt.groupId()));
                        continue;
                    }
                    RateLimitedOkta.Result post = okta.call(HttpMethod.POST, "/api/v1/users?activate=" + opt.activate(), Map.of("profile", profile));
                    if (!post.ok()) throw new OktaApiException(post.status(), post.body());
                    id = post.str("id");
                    created++;
                    report(n, login, "created", id, post, "+ created      " + login + " (" + id + ", " + post.str("status") + ")");
                } else {
                    throw new OktaApiException(get.status(), get.body());
                }
                if (opt.groupId() != null && opt.apply()) {
                    RateLimitedOkta.Result put = okta.call(HttpMethod.PUT, "/api/v1/groups/" + opt.groupId() + "/users/" + id, null);
                    if (put.status() != 204) throw new OktaApiException(put.status(), put.body());
                    groupAdds++;
                    report(n, login, "group-add", id, put, "  in group     " + opt.groupId());
                }
            } catch (OktaApiException e) {
                failed++;
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("row", n);
                f.put("login", login);
                f.put("action", "failed");
                f.put("status", e.status());
                f.put("errorCode", e.errorCode());
                f.put("errorId", e.errorId());
                f.put("message", e.getMessage());
                audit.write(f);
                out.println("! failed       " + login + ": " + e.getMessage());
            }
        }
        Summary s = new Summary(n, created, would, existing, groupAdds, failed, okta.retries());
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("action", "summary");
        f.put("summary", s.toString());
        audit.write(f);
        out.println("Summary: " + s + (opt.apply() ? "" : "   (dry run: nothing was written; add --apply)"));
        return s;
    }

    private void report(int row, String login, String action, String id, RateLimitedOkta.Result r, String line) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("row", row);
        f.put("login", login);
        f.put("action", action);
        f.put("userId", id);
        f.put("status", r.status());
        f.put("attempts", r.attempts());
        f.put("rateLimitRemaining", r.remaining());
        f.put("oktaRequestId", r.requestId());
        audit.write(f);
        out.println(line);
    }
}
