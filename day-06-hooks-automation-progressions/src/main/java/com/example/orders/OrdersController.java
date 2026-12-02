package com.example.orders;

import com.example.orders.hooks.BlockedUsers;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OrdersController {

    /** Body of POST /api/orders. */
    public record NewOrder(String item, double total) {
    }

    private final OrderStore store;
    private final BlockedUsers blocked;

    public OrdersController(OrderStore store, BlockedUsers blocked) {
        this.store = store;
        this.blocked = blocked;
    }

    @GetMapping("/healthz")
    public Map<String, String> health() {
        return Map.of("status", "ok", "app", "orders-api");
    }

    // Step 06: the URL rule checked the scope; here the USER's permission is checked (method security)
    @GetMapping("/api/orders")
    @PreAuthorize("hasAuthority('PERM_orders:read')")
    public List<Order> list() {
        // Step 13b: an order is "locked" while its creator's account is deactivated/suspended.
        return store.all().stream().map(o -> o.withLocked(blocked.isBlocked(o.createdBy()))).toList();
    }

    @PostMapping("/api/orders")
    @PreAuthorize("hasAuthority('PERM_orders:create')")
    public ResponseEntity<Order> create(@RequestBody NewOrder body, Principal principal) {
        // principal is null while the API is open (Step 01); from Step 03 it is the token's "sub" (the Okta login).
        String by = principal == null ? "anonymous" : principal.getName();
        return ResponseEntity.status(HttpStatus.CREATED).body(store.create(body.item(), body.total(), by));
    }

    @DeleteMapping("/api/orders/{id}")
    @PreAuthorize("hasAuthority('PERM_orders:delete')")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        return store.delete(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }
}
