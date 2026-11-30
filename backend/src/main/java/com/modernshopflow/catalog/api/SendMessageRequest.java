package com.modernshopflow.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * USA-08 / US-17: Gửi tin nhắn mới trong hội thoại.
 */
public record SendMessageRequest(
        /** TEXT | IMAGE | PRODUCT_REF | ORDER_REF */
        @NotBlank String messageType,
        @NotBlank @Size(max = 2000) String content,
        /** URL ảnh nếu messageType=IMAGE */
        String attachmentUrl,
        /** ID sản phẩm nếu messageType=PRODUCT_REF */
        Long refProductId,
        /** ID đơn hàng nếu messageType=ORDER_REF */
        Long refOrderId) {}
