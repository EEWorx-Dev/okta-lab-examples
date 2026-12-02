package com.example.orders.ops;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Step 17: the bulk provisioning command.
 *
 * <pre>
 *   # dry run (the default): lookups only, nothing is written
 *   java -jar target/okta-orders-api-day06-0.0.1-SNAPSHOT.jar --app.mode=provision --csv=sample-data/new-hires.csv
 *   # rehearse the writes against ../mock-okta (429 on every 4th call)
 *   ... --app.mode=provision --apply --okta-domain=http://localhost:9000 --group-id=00gSALES
 *   # real run (trainer says when): --apply [--activate]
 * </pre>
 */
@Component
@ConditionalOnProperty(name = "app.mode", havingValue = "provision")
public class BulkProvisionCommand implements ApplicationRunner {

    private final String domain;
    private final String token;
    private final String scheme;

    public BulkProvisionCommand(@Value("${app.okta.domain:}") String domain, @Value("${app.okta.token:}") String token,
                                @Value("${app.okta.auth-scheme:Bearer}") String scheme) {
        this.domain = domain;
        this.token = token;
        this.scheme = scheme;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        boolean apply = args.containsOption("apply");
        boolean activate = args.containsOption("activate");
        if (activate && !apply) throw new IllegalArgumentException("--activate only makes sense with --apply");
        String prefix = SystemLogCommand.opt(args, "prefix", System.getenv().getOrDefault("LAB_PREFIX", ""));
        String group = SystemLogCommand.opt(args, "group-id", System.getenv("GROUP_ID"));
        Path csv = Path.of(SystemLogCommand.opt(args, "csv", "sample-data/new-hires.csv"));
        String runId = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(Instant.now());
        Path auditFile = Path.of(SystemLogCommand.opt(args, "audit", "audit/provision-" + runId + ".jsonl"));

        OktaApi okta = new OktaApi(SystemLogCommand.opt(args, "okta-domain", domain), token,
            SystemLogCommand.opt(args, "okta-auth-scheme", scheme));
        System.out.printf("%s %s -> %s%s, audit: %s%n", apply ? "APPLY" : "DRY RUN", csv, okta.domain(),
            group == null || group.isBlank() ? "" : " + group " + group, auditFile);
        try (AuditLog audit = new AuditLog(auditFile, Clock.systemUTC(), runId, apply ? "apply" : "dry-run")) {
            new BulkProvisioner(RateLimitedOkta.standard(okta), audit,
                new BulkProvisioner.Options(apply, activate, group == null || group.isBlank() ? null : group, prefix), System.out)
                .run(BulkProvisioner.readCsv(csv, prefix));
        }
    }
}
