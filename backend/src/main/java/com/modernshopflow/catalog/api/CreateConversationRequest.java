package com.modernshopflow.catalog.api;

import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;

/**
 * USA-08 / US-17: Tạo hội thoại mới (thường do khách hàng khởi tạo).
 */
public record CreateConversationRequest(
        @Size(max = 255) String subject,
        Long relatedProductId,
        Long relatedOrderId,
        /** Tin nhắn đầu tiên */
        @Valid SendMessageRequest firstMessage) {}
