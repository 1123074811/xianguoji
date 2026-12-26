package com.xianguoji.server.module.stat.service.impl;

import com.xianguoji.server.module.stat.controller.StatController;
import com.xianguoji.server.module.stat.mapper.StatisticsMapper;
import com.xianguoji.server.module.stat.mapper.StatisticsMapper.*;
import com.xianguoji.server.module.order.mapper.OrderMapper;
import com.xianguoji.server.module.user.mapper.UserMapper;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.review.mapper.ReviewMapper;
import com.xianguoji.server.module.order.mapper.RefundMapper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 调用真实控制器，SQL 和订单状态变化由 Docker 集成测试覆盖。
class StatServiceImplTest {
    private final StatisticsMapper stats = mock(StatisticsMapper.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final ProductMapper products = mock(ProductMapper.class);
    private final UserMapper users = mock(UserMapper.class);
    private final ReviewMapper reviews = mock(ReviewMapper.class);
    private final RefundMapper refunds = mock(RefundMapper.class);
    private final StatController api = new StatController(orders, stats, users, products, reviews, refunds);
    private final LocalDate today = LocalDate.now();
    private final BigDecimal amount = new BigDecimal("17.11");

    @Test void dashboard() {
        when(stats.totals(today.atStartOfDay())).thenReturn(new Totals(10, 1, amount));
        when(orders.selectCount(any())).thenReturn(3L);
        when(users.selectCount(any())).thenReturn(2L);
        assertEquals(Map.of("todayOrders",10L,"todayRevenue",amount,"todayNewUsers",2L,"pendingOrders",3L),
                api.dashboard().data());
    }

    @Test void emptyDay() {
        when(stats.totals(any())).thenReturn(new Totals(0,0,null));
        assertEquals(BigDecimal.ZERO, api.dashboard().data().get("todayRevenue"));
        assertEquals(BigDecimal.ZERO, api.analysisKpi(1).data().get("avgPrice"));
        assertEquals("0.0", api.analysisKpi(1).data().get("conversionRate"));
    }

    @Test void inclusiveDaysAndConversion() {
        when(stats.totals(today.minusDays(6).atStartOfDay())).thenReturn(new Totals(3,2,amount));
        var kpi = api.analysisKpi(7).data();
        assertEquals("66.7", kpi.get("conversionRate"));
        assertEquals(new BigDecimal("8.56"), kpi.get("avgPrice"));
        assertEquals(2L, kpi.get("orderCount"));
    }

    @Test void trendFillsEmptyDays() {
        when(stats.days(today.minusDays(6),today.plusDays(1))).thenReturn(List.of(new DayCount(today,3)));
        var trend = api.orderTrend(7).data();
        assertEquals(7, trend.size());
        assertEquals(0L, trend.get(0).get("count"));
        assertEquals(3L, trend.get(6).get("count"));
    }

    @Test void rankingUsesPaidRowsOnly() {
        var sold = List.of(new Sold(1,"苹果","",10,2,amount,BigDecimal.TEN,BigDecimal.TEN));
        when(stats.sold(LocalDate.of(1000,1,1),10)).thenReturn(sold);
        assertEquals(sold, api.topProducts(10).data());
        when(stats.sold(today,10)).thenReturn(List.of());
        assertTrue(api.productPerformance(10,1).data().isEmpty());
    }

    @Test void paidBuyerSegments() {
        when(stats.segments(today.minusDays(29).atStartOfDay())).thenReturn(new Segments(1,2,0,1,new BigDecimal("2000")));
        var data = api.customerSegments().data();
        assertEquals(new BigDecimal("500.00"), data.get("avgLtv"));
        var segments = (List<?>) data.get("segments");
        assertEquals(Map.of("label","近30天未购买","count",1L,"percent",25.0),segments.get(3));
        assertEquals(Map.of("label","中价值客户","count",2L,"percent",50.0),segments.get(1));
    }

    @Test void todo() {
        when(orders.selectCount(any())).thenReturn(3L);
        when(products.selectCount(any())).thenReturn(2L);
        when(reviews.selectCount(any())).thenReturn(4L);
        when(refunds.selectCount(any())).thenReturn(1L);
        assertEquals(Map.of("pendingAccept",3L,"stockWarn",2L,"pendingReview",4L,"pendingRefund",1L),api.todo().data());
    }

    @Test void categories() {
        when(stats.categories(today)).thenReturn(List.of(new CategoryTotal("A",BigDecimal.ONE),
                new CategoryTotal("B",BigDecimal.valueOf(2))));
        var result = api.categoryDistribution(1).data();
        assertEquals(new BigDecimal("33.3"), result.get(0).get("percent"));
        assertEquals(new BigDecimal("66.7"), result.get(1).get("percent"));
    }

    @Test void monthAndHourGaps() {
        when(stats.months(any(),any())).thenReturn(List.of(new Monthly(YearMonth.now().toString(),amount)));
        var rows = api.revenueTrend(6).data();
        assertEquals(6,rows.size());
        assertEquals(amount,rows.get(5).get("revenue"));
        when(stats.hours(today.minusDays(29).atStartOfDay())).thenReturn(List.of(new Bucket(23,9)));
        var hours = api.hourlyHeatmap().data();
        assertEquals(24,hours.size());
        assertEquals(9L,hours.get(23).get("count"));
        assertEquals(0L,hours.get(0).get("count"));
    }

    @Test void invalidRangesNeverQuery() {
        assertEquals(4000,api.analysisKpi(0).code());
        assertEquals(4000,api.productPerformance(101,7).code());
        assertEquals(4000,api.categoryDistribution(-1).code());
        assertEquals(4000,api.orderTrend(367).code());
        assertEquals(4000,api.revenueTrend(121).code());
        verifyNoInteractions(stats);
    }
}
