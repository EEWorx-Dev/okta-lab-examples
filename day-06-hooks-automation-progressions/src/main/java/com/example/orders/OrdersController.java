package com.example.orders;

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

    public OrdersController(OrderStore store) {
        this.store = store;
    }

    @GetMapping("/healthz")
    public Map<String, String> health() {
        return Map.of("status", "ok", "app", "orders-api");
    }

    // Step 06: the URL rule checked the scope; here the USER's permission is checked (method security)
    @GetMapping("/api/orders")
    @PreAuthorize("hasAuthority('PERM_orders:read')")
    public List<Order> list() {
        return store.all();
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
