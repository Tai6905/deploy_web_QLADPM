package com.modernshopflow.catalog.web;

import com.modernshopflow.catalog.api.*;
import com.modernshopflow.catalog.domain.CatalogConflictException;
import com.modernshopflow.catalog.service.OrderTrackingService;
import com.modernshopflow.catalog.delivery.DeliveryService;
import com.modernshopflow.catalog.orders.OrderCancellationService;
import com.shopflow.backend.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Tracking endpoints coexist with the storefront /orders contract. */
@RestController("trackingOrderController")
public class OrderController {
    private final OrderTrackingService tracking;
    private final DeliveryService delivery;
    private final OrderCancellationService cancellation;
    private final AccountService accounts;
    private final JdbcTemplate jdbc;
    public OrderController(OrderTrackingService tracking,DeliveryService delivery,OrderCancellationService cancellation,AccountService accounts,JdbcTemplate jdbc) {
        this.tracking=tracking;this.delivery=delivery;this.cancellation=cancellation;this.accounts=accounts;this.jdbc=jdbc;
    }
    @GetMapping("/api/tracking/orders")
    public PageResponse<OrderListItem> list(@RequestParam long userId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return PageResponse.fromPageResult(tracking.listOrders(userId,page,size),page,size);
    }
    @GetMapping("/api/tracking/orders/{id}")
    public OrderDetailResponse detail(@PathVariable long id) {return tracking.getOrder(id);}
    @PatchMapping({"/api/tracking/orders/{id}/status","/orders/{id}/status"})
    @Transactional
    public OrderDetailResponse update(@PathVariable long id,@Valid @RequestBody OrderStatusUpdateRequest input,Authentication auth) {
        tracking.getOrder(id);
        jdbc.queryForObject("SELECT id FROM orders WHERE id=? FOR UPDATE",Long.class,id);
        var actor=accounts.requireUser(auth);
        String target=input.status().toUpperCase(java.util.Locale.ROOT);
        if(java.util.Set.of("PROCESSING","SHIPPING","DELIVERED").contains(target)) {
            jdbc.update("UPDATE orders SET tracking_number=COALESCE(?,tracking_number),carrier=COALESCE(?,carrier) WHERE id=?",input.trackingNumber(),input.carrier(),id);
            delivery.advance(id,switch(target){case "PROCESSING"->"PREPARING";case "SHIPPING"->"SHIPPED";default->"DELIVERED";});
        } else if("CANCELLED".equals(target)) {
            cancellation.cancelForStaff(id,actor.getId(),input.note()==null?"Hủy từ theo dõi đơn hàng":input.note());
        } else if("CONFIRMED".equals(target)) {
            tracking.updateOrderStatus(id,input,actor.getEmail());
        } else throw new CatalogConflictException("Use the delivery, cancellation or return workflow for this transition");
        return tracking.getOrder(id);
    }
    private long owner(Authentication auth,Long requested) {
        long id=accounts.requireUser(auth).getId();
        if(requested!=null && requested!=id) throw new AccessDeniedException("Cannot access another user's notifications");
        return id;
    }
    @GetMapping("/notifications")
    public PageResponse<NotificationResponse> notifications(Authentication auth,@RequestParam(required=false) Long userId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return PageResponse.fromPageResult(tracking.listNotifications(owner(auth,userId),page,size),page,size);
    }
    @PutMapping("/notifications/{id}/read")
    public void read(Authentication auth,@PathVariable long id,@RequestParam(required=false) Long userId) {tracking.markNotificationRead(id,owner(auth,userId));}
}
