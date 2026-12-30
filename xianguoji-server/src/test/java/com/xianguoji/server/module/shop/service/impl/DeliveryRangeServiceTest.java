package com.xianguoji.server.module.shop.service.impl;

import com.xianguoji.server.module.shop.entity.DeliverySetting;
import com.xianguoji.server.module.shop.service.DeliveryWindows;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

/**
 * §2.5 配送范围 & 配送费单元测试
 *
 * TC-UT-DELIVERY-001: 满额免运费
 * TC-UT-DELIVERY-002: 未满额收基础运费
 * TC-UT-DELIVERY-003: 无配送设置返回0
 * TC-UT-DELIVERY-004: freeAmount=0时始终收运费
 * TC-UT-DELIVERY-005: 刚好等于免运费门槛
 * TC-UT-DELIVERY-006: 商品金额为0收基础运费
 */
class DeliveryRangeServiceTest {

    /**
     * TC-UT-DELIVERY-001: 满额免运费
     */
    @Test
    void calculateDeliveryFee_shouldReturnZero_whenAmountExceedsFreeThreshold() {
        // Arrange
        DeliverySetting ds = new DeliverySetting();
        ds.setBaseFee(new BigDecimal("5.00"));
        ds.setFreeAmount(new BigDecimal("99.00"));
        ds.setMinOrderAmount(new BigDecimal("0.01"));


        // Act - 模拟 OrderServiceImpl.calculateDeliveryFee 逻辑
        BigDecimal goodsAmount = new BigDecimal("120.00");
        BigDecimal fee = DeliveryWindows.fee(goodsAmount, ds);

        // Assert
        assertEquals(BigDecimal.ZERO, fee);
    }

    /**
     * TC-UT-DELIVERY-002: 未满额收基础运费
     */
    @Test
    void calculateDeliveryFee_shouldReturnBaseFee_whenAmountBelowFreeThreshold() {
        // Arrange
        DeliverySetting ds = new DeliverySetting();
        ds.setBaseFee(new BigDecimal("5.00"));
        ds.setFreeAmount(new BigDecimal("99.00"));

        // Act
        BigDecimal goodsAmount = new BigDecimal("50.00");
        BigDecimal fee = DeliveryWindows.fee(goodsAmount, ds);

        // Assert
        assertEquals(new BigDecimal("5.00"), fee);
    }

    /**
     * TC-UT-DELIVERY-003: 无配送设置返回0
     */
    @Test
    void calculateDeliveryFee_shouldReturnZero_whenNoDeliverySetting() {
        BigDecimal fee = DeliveryWindows.fee(BigDecimal.TEN, null);

        // Assert
        assertEquals(BigDecimal.ZERO, fee);
    }

    /**
     * TC-UT-DELIVERY-004: freeAmount=0时始终收运费
     */
    @Test
    void calculateDeliveryFee_shouldAlwaysCharge_whenFreeAmountIsZero() {
        // Arrange
        DeliverySetting ds = new DeliverySetting();
        ds.setBaseFee(new BigDecimal("8.00"));
        ds.setFreeAmount(BigDecimal.ZERO); // 无免运费门槛

        // Act - 即使金额很高也应收运费
        BigDecimal goodsAmount = new BigDecimal("999.00");
        BigDecimal fee = DeliveryWindows.fee(goodsAmount, ds);

        // Assert
        assertEquals(new BigDecimal("8.00"), fee);
    }

    /**
     * TC-UT-DELIVERY-005: 刚好等于免运费门槛
     */
    @Test
    void calculateDeliveryFee_shouldReturnZero_whenAmountEqualsFreeThreshold() {
        // Arrange
        DeliverySetting ds = new DeliverySetting();
        ds.setBaseFee(new BigDecimal("5.00"));
        ds.setFreeAmount(new BigDecimal("99.00"));

        // Act - 刚好99元
        BigDecimal goodsAmount = new BigDecimal("99.00");
        BigDecimal fee = DeliveryWindows.fee(goodsAmount, ds);

        // Assert - >= freeAmount 应免运费
        assertEquals(BigDecimal.ZERO, fee);
    }

    /**
     * TC-UT-DELIVERY-006: 商品金额为0收基础运费
     */
    @Test
    void calculateDeliveryFee_shouldReturnBaseFee_whenGoodsAmountIsZero() {
        // Arrange
        DeliverySetting ds = new DeliverySetting();
        ds.setBaseFee(new BigDecimal("5.00"));
        ds.setFreeAmount(new BigDecimal("99.00"));

        // Act
        BigDecimal goodsAmount = BigDecimal.ZERO;
        BigDecimal fee = DeliveryWindows.fee(goodsAmount, ds);

        // Assert
        assertEquals(new BigDecimal("5.00"), fee);
    }

    @Test void minimumAppliesBeforeDeliveryFee() {
        var ds = new DeliverySetting();
        ds.setMinOrderAmount(BigDecimal.TEN);
        assertThrows(com.xianguoji.server.common.exception.BizException.class,
                () -> DeliveryWindows.requireMinimum(new BigDecimal("9.99"), ds));
        assertDoesNotThrow(() -> DeliveryWindows.requireMinimum(BigDecimal.TEN, ds));
        assertDoesNotThrow(() -> DeliveryWindows.requireMinimum(BigDecimal.ONE, null));
    }
}
