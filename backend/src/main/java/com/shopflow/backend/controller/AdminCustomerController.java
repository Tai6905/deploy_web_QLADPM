package com.shopflow.backend.controller;

import com.modernshopflow.catalog.api.PageResponse;
import com.shopflow.backend.service.AccountService;
import com.shopflow.backend.service.AccountService.AccountProfile;
import com.shopflow.backend.service.CustomerCrmService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;

/** Customer administration for shop owners. */
@RestController
@RequestMapping("/admin/customers")
public class AdminCustomerController {
    private final AccountService accounts;
    private final CustomerCrmService crm;

    public AdminCustomerController(AccountService accounts, CustomerCrmService crm) { this.accounts = accounts; this.crm = crm; }

    @GetMapping
    public PageResponse<AccountProfile> list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(name = "q", required = false) String query) {
        return accounts.customers(page, size, query);
    }

    @GetMapping("/{id}")
    public CustomerCrmService.CustomerDetail get(@PathVariable long id) { return crm.detail(id); }

    @PatchMapping("/{id}/status")
    public AccountProfile setStatus(@PathVariable long id, @Valid @RequestBody StatusRequest request) {
        return accounts.setCustomerActive(id, request.active());
    }

    public record StatusRequest(@NotNull Boolean active) {}
}
