package com.modernshopflow.catalog.dashboard;

import com.modernshopflow.catalog.dashboard.DashboardDtos.DashboardSummary;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.stream.LongStream;
import java.util.stream.Collectors;
import com.modernshopflow.catalog.dashboard.DashboardDtos.RevenueDay;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Validates dashboard ranges and maps aggregate database values to the public response. */
@Service
public class DashboardService {
    private static final Map<String, Long> RANGE_DAYS = Map.of("7d", 7L, "30d", 30L, "90d", 90L);
    private final DashboardRepository repository;

    public DashboardService(DashboardRepository repository) {
        this.repository = repository;
    }

    public DashboardSummary summary(String range) {
        return summary(range, OffsetDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
    }

    // A bounded calendar window keeps reporting predictable, including leap years.
    DashboardSummary summary(String range, OffsetDateTime now) {
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        OffsetDateTime to = now.atZoneSameInstant(zone).toOffsetDateTime();
        LocalDate lastDate = to.toLocalDate();
        Long rollingDays = RANGE_DAYS.get(range);
        LocalDate firstDate;
        if (rollingDays != null) firstDate = lastDate.minusDays(rollingDays - 1);
        else if ("1y".equals(range)) firstDate = lastDate.withDayOfMonth(1).minusMonths(11);
        else if ("5y".equals(range)) firstDate = lastDate.withDayOfYear(1).minusYears(4);
        else throw new IllegalArgumentException("range must be 7d, 30d, 90d, 1y, or 5y");
        long days = ChronoUnit.DAYS.between(firstDate, lastDate) + 1;
        OffsetDateTime from = firstDate.atStartOfDay(zone).toOffsetDateTime();
        DashboardRepository.Metrics metrics = repository.summarize(from, to);
        var revenueByDate = metrics.dailyRevenue().stream().collect(Collectors.toMap(RevenueDay::date, RevenueDay::revenue));
        var dailyRevenue = LongStream.range(0, days)
                .mapToObj(day -> from.toLocalDate().plusDays(day).toString())
                .map(date -> new RevenueDay(date, revenueByDate.getOrDefault(date, 0L))).toList();
        return new DashboardSummary(range, metrics.revenue(), metrics.orderCount(), metrics.lowStockCount(), from, to,
                metrics.paidOrderCount(), dailyRevenue, metrics.purchasingTotal(), metrics.inventoryCostEstimate(), metrics.unpricedReceiptCount());
    }
}
