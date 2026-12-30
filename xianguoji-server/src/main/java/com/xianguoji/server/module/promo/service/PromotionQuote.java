package com.xianguoji.server.module.promo.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xianguoji.server.module.promo.entity.PromotionRule;
import com.xianguoji.server.module.promo.mapper.PromotionRuleMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/** 同一时刻的满减金额、命中档位与下一档。有效期为 [开始, 结束)。 */
public record PromotionQuote(BigDecimal discount, String applied, String next) {
    public static PromotionQuote load(PromotionRuleMapper mapper, BigDecimal amount) {
        if (amount.signum() <= 0) return new PromotionQuote(BigDecimal.ZERO, "", "");
        var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        var rules = mapper.selectList(new LambdaQueryWrapper<PromotionRule>()
                .eq(PromotionRule::getStatus, 1)
                .and(q -> q.isNull(PromotionRule::getStartTime).or().le(PromotionRule::getStartTime, now))
                .and(q -> q.isNull(PromotionRule::getEndTime).or().gt(PromotionRule::getEndTime, now))
                .orderByDesc(PromotionRule::getMinAmount, PromotionRule::getDiscount, PromotionRule::getId));
        return evaluate(rules, amount);
    }

    static PromotionQuote evaluate(List<PromotionRule> sorted, BigDecimal amount) {
        String next = "";
        for (var rule : sorted) {
            if (rule.getMinAmount().compareTo(amount) <= 0)
                return new PromotionQuote(rule.getDiscount().min(amount), rule.getName() == null ? "" : rule.getName(), next);
            next = "再购" + rule.getMinAmount().subtract(amount) + "元可享" + rule.getName();
        }
        return new PromotionQuote(BigDecimal.ZERO, "", next);
    }
}
