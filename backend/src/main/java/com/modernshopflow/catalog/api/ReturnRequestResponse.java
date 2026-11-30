package com.modernshopflow.catalog.api;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * US-12 / USA-07: Chi tiết yêu cầu đổi/trả hàng trả về cho cả khách hàng và admin.
 */
public record ReturnRequestResponse(
        Long id,
        Long orderId,
        String orderCode,
        Long userId,
        String requestType,
        String reason,
        String status,
        String adminNote,
        BigDecimal refundAmount,
        String refundMethod,
        OffsetDateTime requestedAt,
        OffsetDateTime resolvedAt,
        List<String> attachmentUrls,
        List<StatusHistoryItem> statusHistory) {

    public record StatusHistoryItem(
            Long id,
            String oldStatus,
            String newStatus,
            String changedByName,
            String note,
            OffsetDateTime createdAt) {}
}
