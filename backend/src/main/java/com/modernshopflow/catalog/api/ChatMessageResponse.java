package com.modernshopflow.catalog.api;

import java.time.OffsetDateTime;

/**
 * USA-08 / US-17: Tin nhắn trong một hội thoại.
 * messageType: TEXT | IMAGE | PRODUCT_REF | ORDER_REF
 */
public record ChatMessageResponse(
        Long id,
        Long conversationId,
        Long senderId,
        String senderName,
        String messageType,
        String content,
        String attachmentUrl,
        Long refProductId,
        Long refOrderId,
        boolean read,
        OffsetDateTime createdAt) {}
