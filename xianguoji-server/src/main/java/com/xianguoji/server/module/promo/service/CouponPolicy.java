package com.xianguoji.server.module.promo.service;

import com.xianguoji.server.module.promo.entity.Coupon;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/** 领券、选券与结算共用有效期、范围及面额规则。 */
public final class CouponPolicy {
    private CouponPolicy() {}

    public static boolean validAmount(Integer type, BigDecimal amount) {
        return amount != null && amount.signum() > 0 && amount.stripTrailingZeros().scale() <= 2
                && (Integer.valueOf(1).equals(type)
                || (Integer.valueOf(2).equals(type) && amount.compareTo(BigDecimal.ONE) < 0));
    }

    public static boolean active(Coupon c, LocalDateTime now) {
        if (c == null || !Integer.valueOf(1).equals(c.getStatus()) || !validAmount(c.getType(), c.getAmount())) {
            return false;
        }
        if (Integer.valueOf(2).equals(c.getValidType())) {
            return c.getValidDays() != null && c.getValidDays() > 0;
        }
        return (c.getStartTime() == null || !c.getStartTime().isAfter(now))
                && c.getEndTime() != null && c.getEndTime().isAfter(now);
    }

    public static boolean exhausted(Coupon c) {
        return c.getTotal() != null && c.getTotal() > 0 && c.getReceivedCount() >= c.getTotal();
    }

    public static String unavailableReason(Coupon c, LocalDateTime now, BigDecimal total, List<Long> products) {
        if (!active(c, now)) return "优惠券未生效或已结束";
        if (total.compareTo(c.getMinAmount()) < 0) return "未满" + c.getMinAmount() + "元";
        if (Integer.valueOf(2).equals(c.getScope()) && (products == null || c.getScopeProductIds() == null
                || c.getScopeProductIds().stream().noneMatch(id -> id != null && products.contains(id.longValue())))) {
            return "该商品不在适用范围";
        }
        return null;
    }

    /** 满减后再打折，实付金额四舍五入到分，优惠不抵扣运费。 */
    public static BigDecimal discount(Coupon c, BigDecimal remaining) {
        if (c.getType() == 2) {
            return remaining.subtract(remaining.multiply(c.getAmount()).setScale(2, RoundingMode.HALF_UP));
        }
        return remaining.min(c.getAmount());
    }
}
