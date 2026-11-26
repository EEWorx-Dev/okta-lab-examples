package lab;

import com.okta.sdk.resource.api.SystemLogApi;
import com.okta.sdk.resource.client.ApiException;
import com.okta.sdk.resource.model.LogEvent;
import com.okta.sdk.resource.model.LogTarget;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.stream.Collectors;

/**
 * Lab 4.6: bounded System Log query (since + until + filter/q), newest first.
 *
 * Env: OKTA_DOMAIN, OKTA_API_TOKEN (or OAuth vars with okta.logs.read)
 *      FILTER (default: user lifecycle + group membership events), Q (keyword), HOURS (default 2), MAX (default 10)
 * Run: mvn -q compile exec:java -Dmain=lab.SystemLog
 */
public class SystemLog {
    public static void main(String[] args) {
        SystemLogApi logApi = new SystemLogApi(Okta.client());
        String filter = Okta.env("FILTER", "eventType sw \"user.lifecycle\" or eventType sw \"group.user_membership\"");
        String q = Okta.env("Q", null);
        int max = Integer.parseInt(Okta.env("MAX", "10"));
        Instant until = Instant.now();
        Instant since = until.minus(Long.parseLong(Okta.env("HOURS", "2")), ChronoUnit.HOURS);
        try {
            System.out.println("== " + since + " .. " + until + "  filter: " + filter);
            int n = 0;
            // Parameter order: since, until, after, filter, q, limit, sortOrder
            for (LogEvent e : logApi.listLogEventsPaged(since.toString(), until.toString(), null, filter, q, max, "DESCENDING")) {
                String targets = e.getTarget() == null ? "" :
                        e.getTarget().stream().map(LogTarget::getAlternateId).collect(Collectors.joining(","));
                System.out.printf("%s  %-36s %-8s actor=%s target=%s%n", e.getPublished(), e.getEventType(),
                        e.getOutcome() == null ? "" : e.getOutcome().getResult(),
                        e.getActor() == null ? "" : e.getActor().getAlternateId(), targets);
                if (++n >= max) break;
            }
            if (n == 0) System.out.println("(no events)");
        } catch (ApiException e) {
            System.err.println(Okta.explain(e));
            System.exit(1);
        }
    }
}
