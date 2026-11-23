package com.modernshopflow.catalog.workspace;

import com.modernshopflow.catalog.domain.CatalogConflictException;
import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Owner-only voucher management. Checkout uses the same vouchers and usage counters. */
@RestController
@RequestMapping("/api/vouchers")
public class VoucherController {
    private final JdbcTemplate jdbc;
    public VoucherController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Input(
            @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,50}") String code,
            @NotBlank @Size(max=255) String title,
            @NotNull @Pattern(regexp="PERCENTAGE|FIXED_AMOUNT") String discountType,
            @NotNull @DecimalMin("1") @DecimalMax("9999999999") @Digits(integer=10,fraction=0) BigDecimal discountValue,
            @DecimalMin("1") @DecimalMax("9999999999") @Digits(integer=10,fraction=0) BigDecimal maxDiscountAmount,
            @NotNull @Min(0) @Max(9999999999L) Long minOrderValue,
            @Positive Integer maxUsagesTotal,
            @NotNull @Positive Integer maxUsagesPerUser,
            @NotNull OffsetDateTime validFrom, @NotNull OffsetDateTime validTo,
            @NotNull @Pattern(regexp="ACTIVE|INACTIVE") String status) {}
    public record Voucher(long id, String code, String title, String discountType, BigDecimal discountValue,
            BigDecimal maxDiscountAmount, long minOrderValue, Integer maxUsagesTotal, int maxUsagesPerUser,
            OffsetDateTime validFrom, OffsetDateTime validTo, String status, int currentUsageCount) {}

    @GetMapping public List<Voucher> list() {
        return jdbc.query("SELECT * FROM vouchers ORDER BY id DESC", this::map);
    }
    @PostMapping @Transactional public Voucher create(@Valid @RequestBody Input input) {
        validate(input);
        String code = input.code().toUpperCase(Locale.ROOT);
        checkDuplicate(code, -1);
        var key = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                var statement = connection.prepareStatement("""
                    INSERT INTO vouchers(code,title,discount_type,discount_value,max_discount_amount,min_order_value,
                        max_usages_total,max_usages_per_user,valid_from,valid_to,status) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                    """, new String[]{"id"});
                Object[] values = values(input, code);
                for (int i=0; i<values.length; i++) statement.setObject(i+1, values[i]);
                return statement;
            }, key);
        } catch (DuplicateKeyException e) { throw new CatalogConflictException("Mã voucher đã tồn tại."); }
        if (key.getKey() == null) throw new IllegalStateException("Voucher ID was not returned");
        return get(key.getKey().longValue(), false);
    }
    @PutMapping("/{id}") @Transactional public Voucher update(@PathVariable long id, @Valid @RequestBody Input input) {
        validate(input);
        Voucher current = get(id, true);
        String code = input.code().toUpperCase(Locale.ROOT);
        if (current.currentUsageCount()>0 && !current.code().equals(code))
            throw new CatalogConflictException("Không thể đổi mã voucher đã được sử dụng.");
        if (input.maxUsagesTotal()!=null && input.maxUsagesTotal()<current.currentUsageCount())
            throw new CatalogConflictException("Giới hạn lượt dùng không được thấp hơn số lượt đã dùng.");
        checkDuplicate(code, id);
        Object[] values = values(input, code), parameters = java.util.Arrays.copyOf(values, values.length+1);
        parameters[values.length] = id;
        try {
            jdbc.update("""
                UPDATE vouchers SET code=?,title=?,discount_type=?,discount_value=?,max_discount_amount=?,min_order_value=?,
                    max_usages_total=?,max_usages_per_user=?,valid_from=?,valid_to=?,status=?,updated_at=CURRENT_TIMESTAMP WHERE id=?
                """, parameters);
        } catch (DuplicateKeyException e) { throw new CatalogConflictException("Mã voucher đã tồn tại."); }
        return get(id, false);
    }
    private void validate(Input input) {
        if (!input.validTo().isAfter(input.validFrom())) throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu.");
        if ("PERCENTAGE".equals(input.discountType()) && input.discountValue().compareTo(BigDecimal.valueOf(100))>0)
            throw new IllegalArgumentException("Mức giảm phần trăm phải từ 1 đến 100.");
    }
    private void checkDuplicate(String code, long id) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM vouchers WHERE UPPER(code)=? AND id<>?", Long.class, code,id)>0)
            throw new CatalogConflictException("Mã voucher đã tồn tại.");
    }
    private Object[] values(Input input, String code) {
        return new Object[]{code,input.title().trim(),input.discountType(),input.discountValue(),input.maxDiscountAmount(),
            input.minOrderValue(),input.maxUsagesTotal(),input.maxUsagesPerUser(),input.validFrom(),input.validTo(),input.status()};
    }
    private Voucher get(long id, boolean lock) {
        var result=jdbc.query("SELECT * FROM vouchers WHERE id=?"+(lock?" FOR UPDATE":""),this::map,id);
        if (result.isEmpty()) throw new CatalogNotFoundException("Không tìm thấy voucher.");
        return result.getFirst();
    }
    private Voucher map(ResultSet rs,int row) throws SQLException {
        return new Voucher(rs.getLong("id"),rs.getString("code"),rs.getString("title"),rs.getString("discount_type"),
            rs.getBigDecimal("discount_value"),rs.getBigDecimal("max_discount_amount"),rs.getLong("min_order_value"),
            (Integer)rs.getObject("max_usages_total"),rs.getInt("max_usages_per_user"),rs.getObject("valid_from",OffsetDateTime.class),
            rs.getObject("valid_to",OffsetDateTime.class),rs.getString("status"),rs.getInt("current_usage_count"));
    }
}
