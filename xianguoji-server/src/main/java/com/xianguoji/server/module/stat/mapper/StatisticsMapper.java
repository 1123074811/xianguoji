package com.xianguoji.server.module.stat.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 只返回图表所需的聚合行，不在应用层加载历史订单明细。 */
@Mapper
public interface StatisticsMapper {
    record Totals(long orders, long paid, BigDecimal revenue) {}
    record DayCount(LocalDate day, long quantity) {}
    record Bucket(int bucket, long quantity) {}
    record Monthly(String period, BigDecimal revenue) {}
    record Segments(long high, long medium, long low, long inactive, BigDecimal revenue) {}

    @Select("""
        SELECT COUNT(*) AS orders, COUNT(CASE WHEN pay_status=1 THEN 1 END) AS paid,
               SUM(CASE WHEN pay_status=1 THEN (pay_amount - COALESCE((SELECT SUM(rf.amount) FROM refund rf WHERE rf.order_id=`order`.id AND rf.status=3),0)) END) AS revenue
        FROM `order` WHERE created_at >= #{start}
        """)
    Totals totals(@Param("start") LocalDateTime start);

    @Select("""
        SELECT DATE(created_at) AS order_day, COUNT(*) AS quantity
        FROM `order` WHERE created_at >= #{start} AND created_at < #{end}
        GROUP BY DATE(created_at)
        """)
    List<DayCount> days(@Param("start") LocalDate start, @Param("end") LocalDate end);

    @Select("""
        SELECT status AS bucket, COUNT(*) AS quantity FROM `order`
        WHERE created_at >= #{start} GROUP BY status ORDER BY status
        """)
    List<Bucket> statuses(@Param("start") LocalDateTime start);

    @Select("""
        SELECT HOUR(created_at) AS bucket, COUNT(*) AS quantity FROM `order`
        WHERE created_at >= #{start} GROUP BY HOUR(created_at)
        """)
    List<Bucket> hours(@Param("start") LocalDateTime start);

    @Select("""
        SELECT DATE_FORMAT(created_at, '%Y-%m') AS period, SUM((pay_amount - COALESCE((SELECT SUM(rf.amount) FROM refund rf WHERE rf.order_id=`order`.id AND rf.status=3),0))) AS revenue
        FROM `order` WHERE pay_status=1 AND created_at >= #{start} AND created_at < #{end}
        GROUP BY DATE_FORMAT(created_at, '%Y-%m')
        """)
    List<Monthly> months(@Param("start") LocalDate start, @Param("end") LocalDate end);

    // 先分页再关联订单，确保只统计本页客户。无订单时 COUNT(o.id) 返回 0。
    record CustomerRow(long id, String nickname, String avatar, String phone, String tag,
                       LocalDateTime registered, long orders, BigDecimal spend,
                       LocalDateTime latest, long total) {}

    @Select("""
        SELECT u.id, u.nickname, u.avatar, u.phone, u.tag, u.register_time,
               COUNT(o.id) AS orders, SUM(CASE WHEN o.pay_status=1 THEN (o.pay_amount - COALESCE((SELECT SUM(rf.amount) FROM refund rf WHERE rf.order_id=o.id AND rf.status=3),0)) END) AS spend,
               MAX(o.created_at) AS latest, (SELECT COUNT(*) FROM `user`) AS total
        FROM (SELECT id, nickname, avatar, phone, tag, register_time FROM `user`
              ORDER BY register_time DESC, id DESC LIMIT #{size} OFFSET #{offset}) u
        LEFT JOIN `order` o ON o.user_id=u.id
        GROUP BY u.id, u.nickname, u.avatar, u.phone, u.tag, u.register_time
        ORDER BY u.register_time DESC, u.id DESC
        """)
    List<CustomerRow> page(@Param("offset") long offset, @Param("size") int size);

    @Select("""
        SELECT COUNT(*) AS orders, COUNT(CASE WHEN pay_status=1 THEN 1 END) AS paid,
               SUM(CASE WHEN pay_status=1 THEN (pay_amount - COALESCE((SELECT SUM(rf.amount) FROM refund rf WHERE rf.order_id=`order`.id AND rf.status=3),0)) END) AS revenue
        FROM `order` WHERE user_id=#{id}
        """)
    Totals customer(@Param("id") long id);

    @Select("""
        SELECT COUNT(CASE WHEN active AND spend >= 1000 THEN 1 END) AS high_count,
               COUNT(CASE WHEN active AND spend >= 300 AND spend < 1000 THEN 1 END) AS medium_count,
               COUNT(CASE WHEN active AND spend < 300 THEN 1 END) AS low_count,
               COUNT(CASE WHEN NOT active THEN 1 END) AS inactive,
               SUM(spend) AS revenue
        FROM (SELECT SUM((pay_amount - COALESCE((SELECT SUM(rf.amount) FROM refund rf WHERE rf.order_id=`order`.id AND rf.status=3),0))) AS spend, MAX(created_at) >= #{since} AS active
              FROM `order` WHERE pay_status=1 AND user_id IS NOT NULL GROUP BY user_id) totals
        """)
    Segments segments(@Param("since") LocalDateTime since);

    record Shipping(long orders, long completed) {}

    @Select("""
        SELECT COUNT(*), COUNT(CASE WHEN status=5 THEN 1 END)
        FROM `order` WHERE delivery_type=1 AND pay_status=1 AND created_at >= #{since}
        """)
    Shipping shipping(@Param("since") LocalDateTime since);

    // 用累计分摊金额之差处理尾分，避免各行独立取整后与整单相差一分钱。
    String PAID_LINES = """
        WITH detail AS (
            SELECT i.product_id, i.product_name, i.quantity, i.subtotal,
                   GREATEST((o.pay_amount - COALESCE((SELECT SUM(rf.amount) FROM refund rf WHERE rf.order_id=o.id AND rf.status=3),0)) - COALESCE(o.delivery_fee,0),0) AS net,
                   SUM(i.subtotal) OVER (PARTITION BY o.id ORDER BY i.id) AS running,
                   SUM(i.subtotal) OVER (PARTITION BY o.id) AS gross
            FROM `order` o JOIN order_item i ON i.order_id=o.id
            WHERE o.pay_status=1 AND o.created_at >= #{since}
        ), sold AS (
            SELECT product_id, MAX(product_name) AS product_name, SUM(quantity) AS sales,
                   SUM(CASE WHEN gross=0 THEN 0 ELSE
                       ROUND(net*running/gross,2) - ROUND(net*(running-subtotal)/gross,2)
                   END) AS revenue
            FROM detail GROUP BY product_id
        )
        """;

    record Sold(long id, String name, String mainImage, Integer totalStock, long sales,
                BigDecimal revenue, BigDecimal minPrice, BigDecimal maxPrice) {}

    @Select(PAID_LINES + """
        SELECT s.product_id, COALESCE(p.name,s.product_name), p.main_image, p.total_stock,
               s.sales, s.revenue, p.min_price, p.max_price
        FROM sold s LEFT JOIN product p ON p.id=s.product_id
        ORDER BY s.sales DESC, s.product_id LIMIT #{limit}
        """)
    List<Sold> sold(@Param("since") LocalDate since, @Param("limit") int limit);

    record CategoryTotal(String name, BigDecimal amount) {}

    @Select(PAID_LINES + """
        SELECT COALESCE(c.name,'未分类'), SUM(s.revenue) AS amount FROM sold s
        LEFT JOIN product p ON p.id=s.product_id LEFT JOIN category c ON c.id=p.category_id
        GROUP BY c.id, c.name ORDER BY amount DESC, c.id
        """)
    List<CategoryTotal> categories(@Param("since") LocalDate since);
}
