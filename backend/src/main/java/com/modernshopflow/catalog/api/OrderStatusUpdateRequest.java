package com.modernshopflow.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body for updating order status (PATCH /orders/{id}/status).
 */
public record OrderStatusUpdateRequest(
        @NotBlank @Size(max = 30) String status,
        @Size(max = 100) String trackingNumber,
        @Size(max = 100) String carrier,
        @Size(max = 1000) String note) {}
