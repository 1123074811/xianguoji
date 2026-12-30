package com.xianguoji.server.module.promo.service;

import com.xianguoji.server.module.promo.entity.PromotionRule;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PromotionQuoteTest {
    private static PromotionRule tier(int threshold, int discount) {
        var rule = new PromotionRule();
        rule.setName("满" + threshold + "减" + discount);
        rule.setMinAmount(BigDecimal.valueOf(threshold));
        rule.setDiscount(BigDecimal.valueOf(discount));
        return rule;
    }

    @Test void closestUpcomingTierAndCurrentDiscountAreIndependent() {
        var tiers = List.of(tier(99, 10), tier(30, 3), tier(15, 2));
        var result = PromotionQuote.evaluate(tiers, BigDecimal.valueOf(20));
        assertEquals("再购10元可享满30减3", result.next());
        assertEquals("满15减2", result.applied());
        assertEquals(BigDecimal.valueOf(2), result.discount());
        assertEquals(BigDecimal.valueOf(3), PromotionQuote.evaluate(tiers, BigDecimal.valueOf(30)).discount());
    }

    @Test void discountCannotExceedGoodsAmount() {
        assertEquals(BigDecimal.ONE, PromotionQuote.evaluate(List.of(tier(1, 5)), BigDecimal.ONE).discount());
    }
}
