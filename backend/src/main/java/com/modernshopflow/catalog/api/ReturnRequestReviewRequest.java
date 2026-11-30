package com.modernshopflow.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * USA-07 / US-12: Admin/Seller xử lý (duyệt hoặc từ chối) yêu cầu đổi/trả.
 */
public record ReturnRequestReviewRequest(
        /** APPROVED | REJECTED | RETURNING | COMPLETED */
        @NotBlank String newStatus,
        @Size(max = 2000) String adminNote,
        /** Chỉ cần khi newStatus=COMPLETED và requestType=RETURN */
        java.math.BigDecimal refundAmount,
        /** BANK_TRANSFER | WALLET | COD */
        String refundMethod, Boolean restockable) {}
