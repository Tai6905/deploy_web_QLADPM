package com.modernshopflow.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * US-12: Form gửi yêu cầu đổi/trả hàng từ phía khách hàng.
 * Khả dụng trong vòng 7 ngày kể từ khi nhận hàng (kiểm tra ở service).
 */
public record ReturnRequestCreateRequest(
        @NotNull Long orderId,
        /** RETURN (trả hàng hoàn tiền) hoặc EXCHANGE (đổi hàng khác) */
        @NotBlank String requestType,
        @NotBlank @Size(max = 500) String reason,
        /** Danh sách URL ảnh/video bằng chứng đã upload */
        @Size(max = 5) List<@Size(max = 500) String> attachmentUrls) {}
