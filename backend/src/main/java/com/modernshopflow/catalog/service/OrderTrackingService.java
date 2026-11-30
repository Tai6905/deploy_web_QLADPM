package com.modernshopflow.catalog.service;

import com.modernshopflow.catalog.api.NotificationResponse;
import com.modernshopflow.catalog.api.OrderDetailResponse;
import com.modernshopflow.catalog.api.OrderListItem;
import com.modernshopflow.catalog.api.OrderStatusUpdateRequest;
import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.modernshopflow.catalog.domain.PageResult;
import com.modernshopflow.catalog.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * Service for order tracking, status transitions and in-app notifications.
 */
@Service
public class OrderTrackingService {

    private static final Set<String> VALID_STATUSES = Set.of(
            "PENDING", "CONFIRMED", "PROCESSING", "SHIPPING", "DELIVERED", "CANCELLED", "RETURNED");

    private final OrderRepository orderRepository;

    public OrderTrackingService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public OrderDetailResponse getOrder(long id) {
        return orderRepository.findOrder(id)
                .orElseThrow(() -> new CatalogNotFoundException("Order " + id + " was not found"));
    }

    public PageResult<OrderListItem> listOrders(long userId, int page, int size) {
        validatePagination(page, size);
        return orderRepository.findOrders(userId, size, page * size);
    }

    /**
     * Transitions the order to a new status, records the history, and
     * creates an in-app notification for the order owner.
     */
    @Transactional
    public OrderDetailResponse updateOrderStatus(long orderId, OrderStatusUpdateRequest request,
                                                  String changedBy) {
        OrderDetailResponse current = getOrder(orderId);
        String newStatus = request.status().toUpperCase(java.util.Locale.ROOT);

        if (!VALID_STATUSES.contains(newStatus)) {
            throw new IllegalArgumentException(
                    "Invalid status: " + newStatus + ". Must be one of: " + VALID_STATUSES);
        }

        validateTransition(current.status(), newStatus);

        orderRepository.updateOrderStatus(orderId, newStatus,
                request.trackingNumber(), request.carrier());

        orderRepository.insertStatusHistory(orderId, current.status(), newStatus,
                changedBy, request.note());

        // Create in-app notification
        String title = buildNotificationTitle(newStatus, current.orderCode());
        String message = buildNotificationMessage(newStatus, current.orderCode(),
                request.trackingNumber(), request.carrier());
        if(current.userId()!=null) orderRepository.insertNotification(
                current.userId(), orderId, "ORDER_STATUS", title, message);

        return getOrder(orderId);
    }

    public PageResult<NotificationResponse> listNotifications(long userId, int page, int size) {
        validatePagination(page, size);
        return orderRepository.findNotifications(userId, size, page * size);
    }

    public void markNotificationRead(long notificationId, long userId) {
        int updated = orderRepository.markNotificationRead(notificationId, userId);
        if (updated == 0) {
            throw new CatalogNotFoundException(
                    "Notification " + notificationId + " was not found for user " + userId);
        }
    }

    // ── Private helpers ─────────────────────────────────────────────────

    private void validateTransition(String from, String to) {
        if (!("PENDING".equals(from) && "CONFIRMED".equals(to))) {
            throw new IllegalArgumentException("Order is already in status: " + to);
        }
        // Simple forward-only transitions
        if ("DELIVERED".equals(from) && !"RETURNED".equals(to)) {
            throw new IllegalArgumentException("Delivered orders can only transition to RETURNED");
        }
        if ("CANCELLED".equals(from)) {
            throw new IllegalArgumentException("Cancelled orders cannot transition to another status");
        }
    }

    private void validatePagination(int page, int size) {
        if (page < 0 || size > 0 && page > Integer.MAX_VALUE / size) throw new IllegalArgumentException("page must be >= 0");
        if (size < 1 || size > 100) throw new IllegalArgumentException("size must be between 1 and 100");
    }

    private String buildNotificationTitle(String status, String orderCode) {
        return switch (status) {
            case "CONFIRMED" -> "Đơn hàng " + orderCode + " đã được xác nhận";
            case "PROCESSING" -> "Đơn hàng " + orderCode + " đang được xử lý";
            case "SHIPPING" -> "Đơn hàng " + orderCode + " đang được giao";
            case "DELIVERED" -> "Đơn hàng " + orderCode + " đã giao thành công";
            case "CANCELLED" -> "Đơn hàng " + orderCode + " đã bị hủy";
            case "RETURNED" -> "Đơn hàng " + orderCode + " đang hoàn trả";
            default -> "Cập nhật đơn hàng " + orderCode;
        };
    }

    private String buildNotificationMessage(String status, String orderCode,
                                             String trackingNumber, String carrier) {
        StringBuilder sb = new StringBuilder();
        sb.append("Đơn hàng ").append(orderCode).append(" đã chuyển sang trạng thái: ").append(status).append(".");
        if (trackingNumber != null && !trackingNumber.isBlank()) {
            sb.append(" Mã vận đơn: ").append(trackingNumber).append(".");
        }
        if (carrier != null && !carrier.isBlank()) {
            sb.append(" Đơn vị vận chuyển: ").append(carrier).append(".");
        }
        return sb.toString();
    }
}
