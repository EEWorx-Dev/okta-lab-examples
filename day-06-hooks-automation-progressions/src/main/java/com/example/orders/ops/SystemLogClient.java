package com.example.orders.ops;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Step 16: read the Okta System Log (Lab 6.1), GET /api/v1/logs, with a filter and pagination.
 *
 * <ul>
 *   <li><b>Bounded query</b>: since AND until. The last page has no Link rel="next", so the loop ends by itself.
 *       (A polling query, since only, ALWAYS has a next link: you'd store it and call it again later.)</li>
 *   <li><b>Pagination</b>: never build the next URL yourself. Follow the Link header rel="next" exactly as given;
 *       its "after" cursor is opaque.</li>
 *   <li><b>filter</b> is a SCIM expression: eventType eq "user.lifecycle.create", eventType sw "user.lifecycle",
 *       outcome.result eq "FAILURE". A malformed one gives 400 E0000031; an unknown field just returns nothing.
 *       <b>q</b> is a keyword search (e.g. a login).</li>
 * </ul>
 *
 * Plain Spring RestClient instead of the Okta Java management SDK: no extra dependency, and you see the HTTP
 * (headers, Link, errors) the SDK would hide. The Lab 6.4 stretch shows the SDK version.
 */
public class SystemLogClient {

    /** One System Log event, trimmed to what the reader prints. */
    public record LogEvent(String uuid, String published, String eventType, String outcome, String reason,
                           String actor, List<String> targets, String displayMessage) {

        static LogEvent from(Map<String, Object> e) {
            Map<String, Object> outcome = map(e.get("outcome"));
            List<String> targets = new ArrayList<>();
            if (e.get("target") instanceof List<?> l) l.forEach(t -> targets.add(name(map(t))));
            return new LogEvent(str(e.get("uuid")), str(e.get("published")), str(e.get("eventType")),
                str(outcome.get("result")), str(outcome.get("reason")), name(map(e.get("actor"))), targets,
                str(e.get("displayMessage")));
        }

        /** OAuth events name a client by ID in alternateId and by label in displayName; prefer the readable one. */
        static String name(Map<String, Object> o) {
            String alt = str(o.get("alternateId"));
            return alt != null && !alt.equals("unknown") ? alt : str(o.get("displayName"));
        }

        /** Shared org: is this event about one of MY ({prefix}-*) objects? Checks actor and targets. */
        public boolean mentions(String prefix) {
            if (prefix == null || prefix.isBlank()) return true;
            String p = prefix.trim().toLowerCase() + "-";
            return actor != null && actor.toLowerCase().startsWith(p)
                || targets.stream().filter(Objects::nonNull).anyMatch(t -> t.toLowerCase().startsWith(p));
        }

        @SuppressWarnings("unchecked")
        static Map<String, Object> map(Object o) {
            return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        }

        static String str(Object o) {
            return o == null ? null : String.valueOf(o);
        }
    }

    /** All events of a bounded query, and how many pages it took. */
    public record Page(List<LogEvent> events, int pages, boolean truncated) {
    }

    private static final Pattern NEXT = Pattern.compile("<([^>]+)>\\s*;\\s*rel=\"next\"");
    private static final ParameterizedTypeReference<List<Map<String, Object>>> EVENTS = new ParameterizedTypeReference<>() { };
    private static final ParameterizedTypeReference<Map<String, Object>> ERROR = new ParameterizedTypeReference<>() { };

    private final OktaApi okta;
    private final RestClient http;

    public SystemLogClient(OktaApi okta) {
        this.okta = okta;
        this.http = RestClient.builder()
            .defaultHeader(HttpHeaders.AUTHORIZATION, okta.authorizationHeader())
            .defaultHeader(HttpHeaders.ACCEPT, "application/json")
            .build();
    }

    /**
     * @param maxPages safety stop for a class demo (the shared org's log is big); 0 = no limit
     */
    public Page read(String filter, String q, Instant since, Instant until, int pageSize, int maxPages) {
        okta.requireConfigured();
        UriComponentsBuilder first = UriComponentsBuilder.fromUriString(okta.domain() + "/api/v1/logs")
            .queryParam("since", since.toString()).queryParam("until", until.toString())
            .queryParam("sortOrder", "ASCENDING").queryParam("limit", pageSize);
        if (filter != null && !filter.isBlank()) first.queryParam("filter", filter);
        if (q != null && !q.isBlank()) first.queryParam("q", q);
        URI url = first.encode().build().toUri();

        List<LogEvent> all = new ArrayList<>();
        int pages = 0;
        while (url != null) {
            if (maxPages > 0 && pages >= maxPages) return new Page(all, pages, true);
            final URI current = url;
            Next next = http.get().uri(current).exchange((req, res) -> {
                if (res.getStatusCode().isError()) throw new OktaApiException(res.getStatusCode().value(), res.bodyTo(ERROR));
                List<Map<String, Object>> body = res.bodyTo(EVENTS);
                return new Next(body == null ? List.of() : body, nextLink(res.getHeaders().get(HttpHeaders.LINK)));
            });
            pages++;
            next.events().forEach(e -> all.add(LogEvent.from(e)));
            url = next.url();
        }
        return new Page(all, pages, false);
    }

    private record Next(List<Map<String, Object>> events, URI url) {
    }

    /** Okta sends one Link header per relation: rel="self" and, if there is more, rel="next". */
    static URI nextLink(List<String> links) {
        if (links == null) return null;
        for (String link : links) {
            Matcher m = NEXT.matcher(link);
            if (m.find()) return URI.create(m.group(1));
        }
        return null;
    }
}
