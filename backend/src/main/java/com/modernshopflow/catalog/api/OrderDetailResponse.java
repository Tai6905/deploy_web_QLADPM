package com.modernshopflow.catalog.api;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Response for GET /orders/{id} – includes full tracking and carrier info.
 */
public record OrderDetailResponse(
        Long id,
        String orderCode,
        Long userId,
        String status,
        long totalAmount,
        String shippingAddress,
        String trackingNumber,
        String carrier,
        String note,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<OrderItemResponse> orderItems,
        List<OrderStatusHistoryResponse> statusHistory) {

    public record OrderItemResponse(
            Long id,
            Long variantId,
            String productName,
            String variantInfo,
            int quantity,
            long unitPrice) {}

    public record OrderStatusHistoryResponse(
            Long id,
            String oldStatus,
            String newStatus,
            String changedBy,
            String note,
            OffsetDateTime createdAt) {}
}
