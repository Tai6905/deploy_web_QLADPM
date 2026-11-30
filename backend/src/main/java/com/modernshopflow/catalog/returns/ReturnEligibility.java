package com.modernshopflow.catalog.returns;

import com.modernshopflow.catalog.domain.CatalogConflictException;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ReturnEligibility {
    private final JdbcTemplate jdbc;
    public ReturnEligibility(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void requireWithinWindow(long orderId) {
        var delivered=jdbc.queryForObject("SELECT COALESCE((SELECT MAX(changed_at) FROM delivery_status_history WHERE order_id=o.id AND to_status='DELIVERED'),o.updated_at) FROM orders o WHERE o.id=?",OffsetDateTime.class,orderId);
        if(delivered==null || delivered.isBefore(OffsetDateTime.now().minusDays(7))) throw new CatalogConflictException("Return requests must be submitted within seven days of delivery");
    }
}
