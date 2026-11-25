package com.modernshopflow.catalog.dashboard;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import com.modernshopflow.catalog.dashboard.DashboardDtos.RevenueDay;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {
    @Mock DashboardRepository repository;
    @InjectMocks DashboardService service;

    @Test void fillsMissingDaysWithZeroAndKeepsPaidOrderCount() {
        String today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).toString();
        when(repository.summarize(any(), any())).thenReturn(new DashboardRepository.Metrics(
                50000, 3, 2, 2, List.of(new RevenueDay(today, 50000))));
        var result = service.summary("7d");
        assertEquals(7, result.dailyRevenue().size());
        assertEquals(today, result.dailyRevenue().getLast().date());
        assertEquals(0, result.dailyRevenue().getFirst().revenue());
        assertEquals(50000, result.dailyRevenue().stream().mapToLong(RevenueDay::revenue).sum());
        assertEquals(2, result.paidOrderCount());
        assertEquals(3, result.orderCount());
    }
    @Test void rejectsUnboundedReportingRange() {
        assertThrows(IllegalArgumentException.class, () -> service.summary("365d"));
    }
    @Test void monthlyWindowIncludesExactlyTwelveCalendarMonthsAndLeapDay() {
        when(repository.summarize(any(), any())).thenReturn(new DashboardRepository.Metrics(10,1,0,1,List.of(new RevenueDay("2024-02-29",10))));
        var result=service.summary("1y",java.time.OffsetDateTime.parse("2024-03-15T12:00:00+07:00"));
        assertEquals("2023-04-01",result.from().toLocalDate().toString());
        assertEquals("2024-03-15",result.to().toLocalDate().toString());
        assertEquals(12,result.dailyRevenue().stream().map(day->day.date().substring(0,7)).distinct().count());
        assertEquals(10,result.dailyRevenue().stream().filter(day->day.date().equals("2024-02-29")).findFirst().orElseThrow().revenue());
    }
    @Test void yearlyWindowIncludesCurrentYearAndFourPreviousYears() {
        when(repository.summarize(any(), any())).thenReturn(new DashboardRepository.Metrics(0,0,0,0,List.of()));
        var result=service.summary("5y",java.time.OffsetDateTime.parse("2026-11-23T12:00:00+07:00"));
        assertEquals("2022-01-01",result.from().toLocalDate().toString());
        assertEquals(5,result.dailyRevenue().stream().map(day->day.date().substring(0,4)).distinct().count());
        assertEquals("2026-11-23",result.dailyRevenue().getLast().date());
        assertTrue(result.dailyRevenue().stream().anyMatch(day->day.date().equals("2024-02-29")));
    }
    @Test void calendarBoundariesUseVietnamTimezoneEvenForAnUtcClock() {
        when(repository.summarize(any(), any())).thenReturn(new DashboardRepository.Metrics(0,0,0,0,List.of()));
        var result=service.summary("5y",java.time.OffsetDateTime.parse("2025-12-31T18:30:00Z"));
        assertEquals("2026-01-01",result.to().toLocalDate().toString());
        assertEquals("2022-01-01",result.from().toLocalDate().toString());
        assertEquals(java.time.ZoneOffset.ofHours(7),result.from().getOffset());
    }

}
