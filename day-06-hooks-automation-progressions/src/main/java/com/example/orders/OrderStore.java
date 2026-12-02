package com.example.orders;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/** In-memory store: no database, so every restart starts again from the seed order. */
@Component
public class OrderStore {

    private final Map<String, Order> orders = new LinkedHashMap<>();
    private final AtomicInteger next = new AtomicInteger(1002);

    public OrderStore() {
        orders.put("A-1001", new Order("A-1001", "Okta YubiKey", 42.50, "seed"));
    }

    public synchronized List<Order> all() {
        return new ArrayList<>(orders.values());
    }

    public synchronized Optional<Order> find(String id) {
        return Optional.ofNullable(orders.get(id));
    }

    public synchronized Order create(String item, double total, String createdBy) {
        Order o = new Order("A-" + next.getAndIncrement(), item, total, createdBy);
        orders.put(o.id(), o);
        return o;
    }

    public synchronized boolean delete(String id) {
        return orders.remove(id) != null;
    }
}
