package com.example.orders;

/**
 * One order. {@code createdBy} is the caller's name ("anonymous" until Step 03 adds Okta tokens).
 * Step 13b: {@code locked} is true while the creator's Okta account is deactivated/suspended (see hooks.BlockedUsers).
 */
public record Order(String id, String item, double total, String createdBy, boolean locked) {

    public Order(String id, String item, double total, String createdBy) {
        this(id, item, total, createdBy, false);
    }

    public Order withLocked(boolean locked) {
        return new Order(id, item, total, createdBy, locked);
    }
}
