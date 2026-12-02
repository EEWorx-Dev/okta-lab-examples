package com.example.orders.hooks;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 13: what the event hook received, newest first, for the trainer or an admin. This URL is under /api/**,
 * so it's the normal Day 5 JWT chain plus a Day 5-style permission check: only FC Admins (PERM_admin).
 */
@RestController
public class HookEventsController {

    private final EventProcessor processor;

    private final BlockedUsers blocked;

    public HookEventsController(EventProcessor processor, BlockedUsers blocked) {
        this.processor = processor;
        this.blocked = blocked;
    }

    @GetMapping("/api/hooks/events")
    @PreAuthorize("hasAuthority('PERM_admin')")
    public List<EventProcessor.Handled> recent() {
        return processor.recent();
    }

    /** Step 13b: users the event hook has blocked (deactivated or suspended in Okta) until Okta says they're back. */
    @GetMapping("/api/hooks/blocked")
    @PreAuthorize("hasAuthority('PERM_admin')")
    public List<BlockedUsers.Entry> blocked() {
        return blocked.list();
    }
}
