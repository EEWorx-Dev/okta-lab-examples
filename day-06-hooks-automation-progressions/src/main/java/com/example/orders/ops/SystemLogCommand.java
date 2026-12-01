package com.example.orders.ops;

import java.io.PrintStream;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Step 16: the System Log reader as a command of the same jar (no web server in this mode):
 *
 * <pre>
 *   java -jar target/okta-orders-api-day06-0.0.1-SNAPSHOT.jar --app.mode=syslog \
 *        --filter='eventType sw "user.lifecycle"' --hours=24 [--q=jd-sam] [--prefix=jd] [--max-pages=20]
 * </pre>
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "syslog")
public class SystemLogCommand implements ApplicationRunner {

    private final OktaApi okta;
    private final PrintStream out = System.out;

    public SystemLogCommand(@Value("${app.okta.domain:}") String domain, @Value("${app.okta.token:}") String token,
                            @Value("${app.okta.auth-scheme:Bearer}") String scheme) {
        this.okta = new OktaApi(domain, token, scheme);
    }

    @Override
    public void run(ApplicationArguments args) {
        String filter = opt(args, "filter", "eventType eq \"user.session.start\"");
        long hours = Long.parseLong(opt(args, "hours", "24"));
        String prefix = opt(args, "prefix", System.getenv().getOrDefault("LAB_PREFIX", ""));
        Instant until = Instant.now();
        Instant since = until.minus(Duration.ofHours(hours));

        SystemLogClient.Page page = new SystemLogClient(okta).read(filter, opt(args, "q", null), since, until,
            Integer.parseInt(opt(args, "limit", "50")), Integer.parseInt(opt(args, "max-pages", "20")));
        int shown = 0;
        for (SystemLogClient.LogEvent e : page.events()) {
            if (!e.mentions(prefix)) continue;   // shared org: someone else's event
            shown++;
            out.printf("%s  %-34s %-8s actor=%s  target=%s%s%n", e.published(), e.eventType(), e.outcome(), e.actor(),
                String.join(", ", e.targets()), e.reason() == null ? "" : "  reason=" + e.reason());
        }
        out.printf("%d of %d event(s) shown for %s since %s, %d page(s)%s%s%n", shown, page.events().size(), filter, since,
            page.pages(), prefix.isBlank() ? "" : " (prefix " + prefix + "-)", page.truncated() ? ", stopped at --max-pages" : "");
    }

    static String opt(ApplicationArguments args, String name, String fallback) {
        return args.containsOption(name) && !args.getOptionValues(name).isEmpty() ? args.getOptionValues(name).get(0) : fallback;
    }
}
