package com.modernshopflow.catalog.api;

/**
 * Summary item for the order list endpoint.
 */
public record OrderListItem(
        Long id,
        String orderCode,
        String status,
        long totalAmount,
        String trackingNumber,
        String carrier,
        java.time.OffsetDateTime createdAt) {}
