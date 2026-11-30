package com.modernshopflow.catalog.orders;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One event stream for legacy storefront and integrated tracking endpoints. */
@Service
public class OrderTrackingEvents {
    private final JdbcTemplate jdbc;
    public OrderTrackingEvents(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public String current(long id) {
        return jdbc.queryForObject("SELECT status FROM integrated_tracking_orders WHERE id=?",String.class,id);
    }
    @Transactional
    public void record(long id,String before,String after,String actor,String note) {
        if(before.equals(after)) return;
        jdbc.update("INSERT INTO order_status_history(order_id,old_status,new_status,changed_by,note) VALUES(?,?,?,?,?)",id,before,after,actor,note);
        jdbc.update("INSERT INTO notifications(user_id,order_id,type,title,message) SELECT customer_id,id,'ORDER_STATUS',?,? FROM orders WHERE id=? AND customer_id IS NOT NULL",
                "Cập nhật đơn hàng", "Đơn hàng đã chuyển sang trạng thái "+after+".",id);
    }
}
