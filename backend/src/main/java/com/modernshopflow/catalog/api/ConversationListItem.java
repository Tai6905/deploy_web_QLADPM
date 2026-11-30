package com.modernshopflow.catalog.api;

import java.time.OffsetDateTime;

/**
 * USA-08 / US-17: Danh sách hội thoại chat (conversation list item).
 */
public record ConversationListItem(
        Long id,
        Long customerId,
        String customerName,
        Long adminId,
        String adminName,
        String subject,
        Long relatedProductId,
        String relatedProductName,
        Long relatedOrderId,
        String relatedOrderCode,
        boolean resolved,
        boolean hasUnread,
        /** Nội dung tin nhắn cuối cùng (preview) */
        String lastMessagePreview,
        OffsetDateTime lastMessageAt) {}
