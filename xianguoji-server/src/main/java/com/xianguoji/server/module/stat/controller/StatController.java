package com.xianguoji.server.module.stat.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.module.catalog.entity.Product;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.order.entity.Order;
import com.xianguoji.server.module.order.mapper.OrderMapper;
import com.xianguoji.server.module.order.mapper.RefundMapper;
import com.xianguoji.server.module.stat.mapper.StatisticsMapper;
import com.xianguoji.server.module.review.entity.Review;
import com.xianguoji.server.module.review.mapper.ReviewMapper;
import com.xianguoji.server.module.user.entity.User;
import com.xianguoji.server.module.user.mapper.UserMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;

@Tag(name = "工作台统计")
@RestController
@RequestMapping("/api/admin/stat")
@RequiredArgsConstructor
@AdminRequired
public class StatController {

    private final OrderMapper orderMapper;
    private final StatisticsMapper stats;
    private final UserMapper userMapper;
    private final ProductMapper productMapper;
    private final ReviewMapper reviewMapper;
    private final RefundMapper refundMapper;

    @Operation(summary = "工作台四指标卡")
    @GetMapping("/dashboard")
    public R<Map<String, Object>> dashboard() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();

        var totals = stats.totals(todayStart);
        long todayOrders = totals.orders();
        BigDecimal todayRevenue = Objects.requireNonNullElse(totals.revenue(), BigDecimal.ZERO);
        // 今日新客
        Long todayNewUsers = userMapper.selectCount(
                new LambdaQueryWrapper<User>().ge(User::getRegisterTime, todayStart));
        // 待处理订单
        Long pendingOrders = orderMapper.selectCount(
                new LambdaQueryWrapper<Order>().eq(Order::getStatus, 1));

        return R.ok(Map.of("todayOrders", todayOrders, "todayRevenue", todayRevenue,
                "todayNewUsers", todayNewUsers, "pendingOrders", pendingOrders));
    }

    @Operation(summary = "近N天订单趋势")
    @GetMapping("/order-trend")
    public R<List<Map<String, Object>>> orderTrend(@RequestParam(defaultValue = "7") int days) {
        if (days < 1 || days > 366) return R.fail(4000, "统计天数应为 1 至 366");
        LocalDate end = LocalDate.now().plusDays(1);
        LocalDate start = end.minusDays(days);
        Map<LocalDate, Long> counts = new HashMap<>();
        stats.days(start, end).forEach(row -> counts.put(row.day(), row.quantity()));
        List<Map<String, Object>> result = new ArrayList<>(days);
        for (LocalDate date = start; date.isBefore(end); date = date.plusDays(1)) {
            result.add(Map.of("date", date.toString(), "count", counts.getOrDefault(date, 0L)));
        }
        return R.ok(result);
    }

    @Operation(summary = "今日订单状态分布")
    @GetMapping("/order-status")
    public R<Map<Integer, Long>> orderStatus() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        Map<Integer, Long> map = new LinkedHashMap<>();
        for (var row : stats.statuses(todayStart)) {
            if (row.bucket() >= 0 && row.bucket() <= 8) map.put(row.bucket(), row.quantity());
        }
        return R.ok(map);
    }

    @Operation(summary = "热销TopN")
    @GetMapping("/top-products")
    public R<List<StatisticsMapper.Sold>> topProducts(@RequestParam(defaultValue = "10") int limit) {
        return productPerformance(limit, 0);
    }

    @GetMapping("/shipping")
    public R<StatisticsMapper.Shipping> shipping() {
        return R.ok(stats.shipping(LocalDate.now().minusDays(6).atStartOfDay()));
    }

    @Operation(summary = "待办")
    @GetMapping("/todo")
    public R<Map<String, Long>> todo() {
        Long pendingAccept = orderMapper.selectCount(new LambdaQueryWrapper<Order>().eq(Order::getStatus, 1));
        Long pendingReview = reviewMapper.selectCount(new LambdaQueryWrapper<Review>().isNull(Review::getMerchantReply));
        Long stockWarn = productMapper.selectCount(
                new LambdaQueryWrapper<Product>().eq(Product::getStatus, 1)
                        .apply("total_stock <= stock_warn_threshold"));
        Long pendingRefund = refundMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.xianguoji.server.module.order.entity.Refund>()
                        .eq(com.xianguoji.server.module.order.entity.Refund::getStatus, 0));

        return R.ok(Map.of("pendingAccept", pendingAccept, "pendingReview", pendingReview,
                "stockWarn", stockWarn, "pendingRefund", pendingRefund));
    }

    @Operation(summary = "经营分析-核心KPI")
    @GetMapping("/analysis/kpi")
    public R<Map<String, Object>> analysisKpi(@RequestParam(defaultValue = "7") int days) {
        if (days < 1 || days > 366) return R.fail(4000, "统计天数应为 1 至 366");
        var totals = stats.totals(LocalDate.now().minusDays(days - 1L).atStartOfDay());
        BigDecimal totalRevenue = Objects.requireNonNullElse(totals.revenue(), BigDecimal.ZERO);
        long orderCount = totals.paid();
        long totalOrders = totals.orders();
        BigDecimal avgPrice = orderCount > 0 ? totalRevenue.divide(BigDecimal.valueOf(orderCount), 2, java.math.RoundingMode.HALF_UP) : BigDecimal.ZERO;
        double conversionRate = totalOrders > 0 ? (double) orderCount / totalOrders * 100 : 0;

        return R.ok(Map.of("totalRevenue", totalRevenue, "orderCount", orderCount,
                "avgPrice", avgPrice, "conversionRate", String.format(Locale.ROOT, "%.1f", conversionRate)));
    }

    @Operation(summary = "经营分析-营收趋势")
    @GetMapping("/analysis/revenue-trend")
    public R<List<Map<String, Object>>> revenueTrend(@RequestParam(defaultValue = "6") int months) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (months < 1 || months > 120) return R.fail(4000, "统计月数应为 1 至 120");
        YearMonth end = YearMonth.now().plusMonths(1);
        YearMonth start = end.minusMonths(months);
        Map<String, BigDecimal> revenue = new HashMap<>();
        stats.months(start.atDay(1), end.atDay(1)).forEach(row -> revenue.put(row.period(), row.revenue()));
        for (YearMonth month = start; month.isBefore(end); month = month.plusMonths(1)) {
            String key = month.toString();
            result.add(Map.of("month", key, "revenue", revenue.getOrDefault(key, BigDecimal.ZERO)));
        }
        return R.ok(result);
    }

    @Operation(summary = "经营分析-品类销售占比")
    @GetMapping("/analysis/category-distribution")
    public R<List<Map<String, Object>>> categoryDistribution(@RequestParam(defaultValue = "0") int days) {
        if (days < 0 || days > 366) return R.fail(4000, "统计天数应为 0 至 366");
        var rows = stats.categories(since(days));
        var total = rows.stream().map(StatisticsMapper.CategoryTotal::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return R.ok(rows.stream().map(row -> Map.<String, Object>of(
                "name", row.name(), "amount", row.amount(), "percent", total.signum() == 0 ? BigDecimal.ZERO :
                        row.amount().movePointRight(2).divide(total, 1, java.math.RoundingMode.HALF_UP))).toList());
    }

    @Operation(summary = "经营分析-客户价值分布")
    @GetMapping("/analysis/customer-segments")
    public R<Map<String, Object>> customerSegments() {
        var summary = stats.segments(LocalDate.now().minusDays(29).atStartOfDay());
        long high = summary.high(), mid = summary.medium(), low = summary.low();
        long churn = summary.inactive();
        long total = high + mid + low + churn;
        List<Map<String, Object>> segments = new ArrayList<>();
        segments.add(buildSeg("高价值客户", high, total));
        segments.add(buildSeg("中价值客户", mid, total));
        segments.add(buildSeg("低价值客户", low, total));
        segments.add(buildSeg("近30天未购买", churn, total));

        BigDecimal avgLtv = total == 0 ? BigDecimal.ZERO :
                summary.revenue().divide(BigDecimal.valueOf(total), 2, java.math.RoundingMode.HALF_UP);

        return R.ok(Map.of("segments", segments, "avgLtv", avgLtv));
    }

    private Map<String, Object> buildSeg(String label, long count, long total) {
        double percent = total > 0 ? (double) count / total * 100 : 0;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("count", count);
        m.put("percent", Math.round(percent * 10.0) / 10.0);
        return m;
    }

    @Operation(summary = "经营分析-商品绩效排行")
    @GetMapping("/analysis/product-performance")
    public R<List<StatisticsMapper.Sold>> productPerformance(@RequestParam(defaultValue = "10") int limit,
                                                            @RequestParam(defaultValue = "0") int days) {
        if (limit < 1 || limit > 100) return R.fail(4000, "排行数量应为 1 至 100");
        if (days < 0 || days > 366) return R.fail(4000, "统计天数应为 0 至 366");
        return R.ok(stats.sold(since(days), limit));
    }

    // 省略周期仍返回累计排行，兼容旧客户端。
    private LocalDate since(int days) {
        return days == 0 ? LocalDate.of(1000, 1, 1) : LocalDate.now().minusDays(days - 1L);
    }

    @Operation(summary = "经营分析-订单时段热力图")
    @GetMapping("/analysis/hourly-heatmap")
    public R<List<Map<String, Object>>> hourlyHeatmap() {
        List<Map<String, Object>> result = new ArrayList<>();
        LocalDateTime start30 = LocalDate.now().minusDays(29).atStartOfDay();
        long[] counts = new long[24];
        stats.hours(start30).forEach(row -> counts[row.bucket()] = row.quantity());
        for (int h = 0; h < counts.length; h++) {
            result.add(Map.of("hour", h, "count", counts[h]));
        }
        return R.ok(result);
    }
}
