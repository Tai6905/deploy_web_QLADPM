package com.modernshopflow.catalog.web;

import com.modernshopflow.catalog.api.*;
import com.modernshopflow.catalog.domain.CatalogConflictException;
import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.modernshopflow.catalog.orders.OrderService;
import com.modernshopflow.catalog.returns.*;
import com.shopflow.backend.service.AccountService;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** US-12/USA-07 use the same partial return lines and stock workflow as the storefront. */
@RestController
public class ReturnRequestController {
    private final JdbcTemplate jdbc;private final AccountService accounts;private final OrderService orders;
    private final ReturnService returns;private final ReturnRepository repository;private final ReturnEligibility eligibility;
    public ReturnRequestController(JdbcTemplate jdbc,AccountService accounts,OrderService orders,ReturnService returns,ReturnRepository repository,ReturnEligibility eligibility) {
        this.jdbc=jdbc;this.accounts=accounts;this.orders=orders;this.returns=returns;this.repository=repository;this.eligibility=eligibility;
    }
    private long customer(Authentication auth,Long requested) {
        var actor=accounts.requireUser(auth);
        if(!"CUSTOMER".equals(actor.getRole()) || requested!=null && requested!=actor.getId()) throw new AccessDeniedException("Customer identity must match the session");
        return actor.getId();
    }
    private void admin(Authentication auth,Long requested) {
        var actor=accounts.requireUser(auth);
        if(!"SHOP_OWNER".equals(actor.getRole()) || requested!=null && requested!=actor.getId()) throw new AccessDeniedException("Shop owner required");
    }
    @PostMapping("/return-requests") @Transactional
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public ReturnRequestResponse create(Authentication auth,@RequestParam(required=false) Long userId,@Valid @RequestBody ReturnRequestCreateRequest input) {
        long actor=customer(auth,userId);orders.getMine(input.orderId(),actor);
        eligibility.requireWithinWindow(input.orderId());
        String type=input.requestType().toUpperCase(java.util.Locale.ROOT);
        if(!Set.of("RETURN","EXCHANGE").contains(type)) throw new IllegalArgumentException("Invalid request type");
        if(input.attachmentUrls()!=null) input.attachmentUrls().forEach(UserProfileController::requireSafeUrl);
        var lines=repository.listReturnableItems(input.orderId()).stream().filter(i->i.returnableQuantity()>0)
                .map(i->new ReturnDtos.ReturnItemRequest(i.orderItemId(),i.returnableQuantity())).toList();
        if(lines.isEmpty()) throw new CatalogConflictException("No remaining items can be returned");
        var created=returns.create(new ReturnDtos.CreateReturnRequest(input.orderId(),input.reason(),lines));
        jdbc.update("UPDATE return_requests SET request_type=?,created_by=? WHERE id=?",type,actor,created.id());
        if(input.attachmentUrls()!=null) for(String url:input.attachmentUrls()) jdbc.update("INSERT INTO return_request_attachments(return_request_id,file_url,file_type) VALUES(?,?,?)",created.id(),url,url.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(mp4|mov|webm)(\\?.*)?")?"VIDEO":"IMAGE");
        history(created.id(),null,"REQUESTED",actor,"Customer request");return detail(created.id(),actor);
    }
    @GetMapping("/return-requests")
    public PageResponse<ReturnRequestResponse> mine(Authentication auth,@RequestParam(required=false) Long userId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return list(customer(auth,userId),null,page,size);
    }
    @GetMapping("/return-requests/{id}")
    public ReturnRequestResponse mineDetail(Authentication auth,@PathVariable long id,@RequestParam(required=false) Long userId){return detail(id,customer(auth,userId));}
    @GetMapping("/admin/return-requests")
    public PageResponse<ReturnRequestResponse> all(Authentication auth,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        admin(auth,null);return list(null,status,page,size);
    }
    @GetMapping("/admin/return-requests/{id}")
    public ReturnRequestResponse adminDetail(Authentication auth,@PathVariable long id,@RequestParam(required=false) Long adminId){admin(auth,adminId);return detail(id,null);}
    @PatchMapping("/admin/return-requests/{id}/review") @Transactional
    public ReturnRequestResponse review(Authentication auth,@PathVariable long id,@RequestParam(required=false) Long adminId,@Valid @RequestBody ReturnRequestReviewRequest input) {
        admin(auth,adminId);long actor=accounts.requireUser(auth).getId();detail(id,null);
        jdbc.queryForObject("SELECT id FROM return_requests WHERE id=? FOR UPDATE",Long.class,id);
        String before=jdbc.queryForObject("SELECT status FROM return_requests WHERE id=?",String.class,id),to=input.newStatus().toUpperCase(java.util.Locale.ROOT);
        if(Set.of("APPROVED","REJECTED").contains(to)) {
            if("APPROVED".equals(to) && input.restockable()==null) throw new IllegalArgumentException("An explicit restockable decision is required");
            returns.update(id,to,"APPROVED".equals(to)?input.restockable():null,Set.of("ROLE_SHOP_OWNER"));
        } else {
            if(!("APPROVED".equals(before)&&"RETURNING".equals(to) || "RETURNING".equals(before)&&"COMPLETED".equals(to))) throw new CatalogConflictException("Invalid return transition");
            if("COMPLETED".equals(to) && "RETURN".equals(detail(id,null).requestType())) {
                BigDecimal maximum=jdbc.queryForObject("SELECT COALESCE(SUM(oi.unit_price*ri.quantity),0) FROM return_request_items ri JOIN order_items oi ON oi.id=ri.order_item_id WHERE ri.return_id=?",BigDecimal.class,id);
                if(input.refundAmount()==null || input.refundAmount().signum()<0 || input.refundAmount().stripTrailingZeros().scale()>0 || input.refundAmount().compareTo(maximum)>0) throw new IllegalArgumentException("Refund exceeds returned line value or is not whole VND");
                if(input.refundMethod()==null || !Set.of("BANK_TRANSFER","WALLET","COD").contains(input.refundMethod())) throw new IllegalArgumentException("Invalid refund method");
            } else if(input.refundAmount()!=null || input.refundMethod()!=null) throw new IllegalArgumentException("Refund data is only accepted for a completed return");
            jdbc.update("UPDATE return_requests SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",to,id);
        }
        jdbc.update("UPDATE return_requests SET admin_note=?,resolved_by=?,refund_amount=?,refund_method=?,resolved_at=CASE WHEN ? IN ('COMPLETED','REJECTED') THEN CURRENT_TIMESTAMP ELSE resolved_at END WHERE id=?",input.adminNote(),actor,"COMPLETED".equals(to)?input.refundAmount():null,"COMPLETED".equals(to)?input.refundMethod():null,to,id);
        history(id,before,to,actor,input.adminNote());return detail(id,null);
    }
    private void history(long id,String from,String to,long actor,String note){jdbc.update("INSERT INTO return_request_history(return_request_id,old_status,new_status,changed_by,note) VALUES(?,?,?,?,?)",id,from,to,actor,note);}
    private PageResponse<ReturnRequestResponse> list(Long owner,String status,int page,int size) {
        if(page<0 || size<1 || size>100 || page>Integer.MAX_VALUE/size) throw new IllegalArgumentException("Invalid pagination");
        String selected="PENDING".equals(status)?"REQUESTED":status;
        if(selected!=null && !Set.of("REQUESTED","APPROVED","REJECTED","RETURNING","COMPLETED","RESTOCKED").contains(selected)) throw new IllegalArgumentException("Invalid return status");
        String where=" FROM return_requests r JOIN orders o ON o.id=r.order_id WHERE (CAST(? AS BIGINT) IS NULL OR o.customer_id=?) AND (CAST(? AS VARCHAR) IS NULL OR r.status=?)";
        long total=jdbc.queryForObject("SELECT COUNT(*)"+where,Long.class,owner,owner,selected,selected);
        var ids=jdbc.queryForList("SELECT r.id"+where+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",Long.class,owner,owner,selected,selected,size,page*size);
        return new PageResponse<>(ids.stream().map(id->detail(id,owner)).toList(),page,size,total,(int)(total/size+(total%size==0?0:1)));
    }
    private ReturnRequestResponse detail(long id,Long owner) {
        var rows=jdbc.query("SELECT r.*,o.customer_id,CAST(o.order_ref AS VARCHAR) AS order_code FROM return_requests r JOIN orders o ON o.id=r.order_id WHERE r.id=? AND (CAST(? AS BIGINT) IS NULL OR o.customer_id=?)",(rs,n)->new ReturnRequestResponse(id,rs.getLong("order_id"),rs.getString("order_code"),rs.getObject("customer_id",Long.class),rs.getString("request_type"),rs.getString("reason"),switch(rs.getString("status")){case "REQUESTED"->"PENDING";case "RESTOCKED"->"COMPLETED";default->rs.getString("status");},rs.getString("admin_note"),rs.getBigDecimal("refund_amount"),rs.getString("refund_method"),rs.getObject("created_at",OffsetDateTime.class),rs.getObject("resolved_at",OffsetDateTime.class),jdbc.queryForList("SELECT file_url FROM return_request_attachments WHERE return_request_id=? ORDER BY id",String.class,id),jdbc.query("SELECT h.*,u.display_name FROM return_request_history h LEFT JOIN users u ON u.id=h.changed_by WHERE h.return_request_id=? ORDER BY h.id",(h,k)->new ReturnRequestResponse.StatusHistoryItem(h.getLong("id"),h.getString("old_status"),h.getString("new_status"),h.getString("display_name"),h.getString("note"),h.getObject("created_at",OffsetDateTime.class)),id)),id,owner,owner);
        if(rows.isEmpty()) throw new CatalogNotFoundException("Return request was not found");return rows.getFirst();
    }
}
