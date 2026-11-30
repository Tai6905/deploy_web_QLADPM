package com.modernshopflow.catalog.api;

/**
 * Notification response for the user notification list.
 */
public record NotificationResponse(
        Long id,
        Long orderId,
        String type,
        String title,
        String message,
        boolean read,
        java.time.OffsetDateTime createdAt) {}
