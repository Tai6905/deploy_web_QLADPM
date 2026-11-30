package com.modernshopflow.catalog.orders;

import com.modernshopflow.catalog.api.PageResponse;
import com.shopflow.backend.service.AccountService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Customer endpoints are distinct from the existing staff tracking routes. */
@RestController
@RequestMapping("/api/account/tracking-orders")
public class CustomerTrackingController {
    private final AccountService accounts;
    private final CustomerTrackingService orders;

    public CustomerTrackingController(AccountService accounts, CustomerTrackingService orders) {
        this.accounts = accounts; this.orders = orders;
    }

    @GetMapping
    public PageResponse<CustomerTrackingService.Summary> list(Authentication auth,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size,
            @RequestParam(required=false) String status) {
        return orders.list(customerId(auth), page, size, status);
    }

    @GetMapping("/{id}")
    public CustomerTrackingService.Detail detail(Authentication auth, @PathVariable long id) {
        return orders.detail(customerId(auth), id);
    }

    private long customerId(Authentication auth) {
        var user = accounts.requireUser(auth);
        if (!"CUSTOMER".equals(user.getRole())) throw new AccessDeniedException("Customer account required");
        return user.getId();
    }
}
