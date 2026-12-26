package com.xianguoji.server.module.promo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.promo.entity.Coupon;
import org.apache.ibatis.annotations.Mapper;

import org.apache.ibatis.annotations.Select;

@Mapper
public interface CouponMapper extends BaseMapper<Coupon> {
    record Summary(long active, long received, long redeemed, java.math.BigDecimal paid) {}

    @Select("""
        SELECT (SELECT COUNT(*) FROM coupon WHERE status=1),
               (SELECT COUNT(*) FROM user_coupon), COUNT(DISTINCT u.id), COALESCE(SUM(o.pay_amount),0)
        FROM `order` o JOIN user_coupon u ON u.id=o.user_coupon_id WHERE o.pay_status=1
        """)
    Summary summary();
}
