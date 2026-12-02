package com.example.orders;

/** One order. {@code createdBy} is the caller's name ("anonymous" until Step 03 adds Okta tokens). */
public record Order(String id, String item, double total, String createdBy) {
}
