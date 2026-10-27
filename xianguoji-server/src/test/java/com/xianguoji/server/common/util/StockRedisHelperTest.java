package com.xianguoji.server.common.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * TC-UT-ORDER-004: StockService.deduct 并发扣减
 */
@ExtendWith(MockitoExtension.class)
class StockRedisHelperTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @InjectMocks
    private StockRedisHelper stockRedisHelper;

    @Mock
    private ValueOperations<String, String> values;

    @BeforeEach
    void initializeScripts() {
        stockRedisHelper.init();
    }

    @AfterEach
    void clearTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    @Test
    void reservationRequiresTransactionBeforeChangingRedis() {
        assertThrows(IllegalStateException.class, () -> stockRedisHelper.reserve(1L, 2));
        verifyNoInteractions(stringRedisTemplate);
    }

    @Test
    void absentCacheUsesDatabaseWithoutCreatingCompensation() {
        beginTransaction();
        when(stringRedisTemplate.opsForValue()).thenReturn(values);
        when(values.get("xgj:stock:sku:1")).thenReturn(null);
        assertTrue(stockRedisHelper.reserve(1L, 2));
        assertTrue(TransactionSynchronizationManager.getSynchronizations().isEmpty());
        verify(stringRedisTemplate, never()).execute(any(DefaultRedisScript.class), anyList(), anyString());
    }

    @Test
    void uncertainDeductionInvalidatesCacheAndAbortsTransaction() {
        beginTransaction();
        when(stringRedisTemplate.opsForValue()).thenReturn(values);
        when(values.get("xgj:stock:sku:1")).thenReturn("10");
        when(stringRedisTemplate.execute(any(DefaultRedisScript.class), anyList(), anyString()))
                .thenThrow(new IllegalStateException("Redis timeout"));
        assertThrows(IllegalStateException.class, () -> stockRedisHelper.reserve(1L, 2));
        verify(stringRedisTemplate).delete("xgj:stock:sku:1");
    }

    @Test
    void unknownTransactionOutcomeInvalidatesCacheInsteadOfAddingStock() {
        beginTransaction();
        when(stringRedisTemplate.opsForValue()).thenReturn(values);
        when(values.get("xgj:stock:sku:1")).thenReturn("10");
        when(stringRedisTemplate.execute(any(DefaultRedisScript.class), anyList(), anyString())).thenReturn(1L);
        assertTrue(stockRedisHelper.reserve(1L, 2));
        TransactionSynchronizationManager.getSynchronizations().forEach(
                sync -> sync.afterCompletion(TransactionSynchronization.STATUS_UNKNOWN));
        verify(stringRedisTemplate).delete("xgj:stock:sku:1");
        verify(stringRedisTemplate, times(1)).execute(any(DefaultRedisScript.class), anyList(), anyString());
    }

    @Test
    void failedPostCommitRestoreInvalidatesCache() {
        beginTransaction();
        when(stringRedisTemplate.execute(any(DefaultRedisScript.class), anyList(), anyString()))
                .thenThrow(new IllegalStateException("Redis timeout"));
        stockRedisHelper.restoreAfterCommit(1L, 2);
        verifyNoInteractions(stringRedisTemplate);
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(stringRedisTemplate).delete("xgj:stock:sku:1");
    }

    /**
     * 测试设置库存
     */
    @Test
    void setStock_shouldSetValueToRedis() {
        // Arrange
        Long skuId = 1L;
        int stock = 100;
        when(stringRedisTemplate.opsForValue()).thenReturn(values);

        // Act
        stockRedisHelper.setStock(skuId, stock);

        // Assert
        verify(stringRedisTemplate.opsForValue()).set("xgj:stock:sku:" + skuId, String.valueOf(stock));
    }

    /**
     * TC-UT-ORDER-004: 库存扣减成功
     */
    @Test
    void deduct_shouldReturnTrue_whenStockIsSufficient() {
        // Arrange
        Long skuId = 1L;
        int quantity = 5;
        when(stringRedisTemplate.execute(any(DefaultRedisScript.class), anyList(), anyString()))
                .thenReturn(1L);

        // Act
        boolean result = stockRedisHelper.deduct(skuId, quantity);

        // Assert
        assertTrue(result);
        verify(stringRedisTemplate).execute(any(DefaultRedisScript.class), 
                eq(Collections.singletonList("xgj:stock:sku:" + skuId)), 
                eq(String.valueOf(quantity)));
    }

    /**
     * TC-UT-ORDER-004: 库存不足扣减失败
     */
    @Test
    void deduct_shouldReturnFalse_whenStockIsInsufficient() {
        // Arrange
        Long skuId = 1L;
        int quantity = 5;
        when(stringRedisTemplate.execute(any(DefaultRedisScript.class), anyList(), anyString()))
                .thenReturn(0L);

        // Act
        boolean result = stockRedisHelper.deduct(skuId, quantity);

        // Assert
        assertFalse(result);
    }

    /**
     * TC-UT-ORDER-004: Redis执行异常
     */
    @Test
    void deduct_shouldReturnFalse_whenRedisReturnsNull() {
        // Arrange
        Long skuId = 1L;
        int quantity = 5;
        when(stringRedisTemplate.execute(any(DefaultRedisScript.class), anyList(), anyString()))
                .thenReturn(null);

        // Act
        boolean result = stockRedisHelper.deduct(skuId, quantity);

        // Assert
        assertFalse(result);
    }

    /**
     * 测试库存回滚
     */
    @Test
    void rollback_shouldExecuteRollbackScript() {
        // Arrange
        Long skuId = 1L;
        int quantity = 5;

        // Act
        stockRedisHelper.rollback(skuId, quantity);

        // Assert
        verify(stringRedisTemplate).execute(any(DefaultRedisScript.class), 
                eq(Collections.singletonList("xgj:stock:sku:" + skuId)), 
                eq(String.valueOf(quantity)));
    }

    /**
     * 测试获取库存 - key存在
     */
    @Test
    void getStock_shouldReturnValue_whenKeyExists() {
        // Arrange
        Long skuId = 1L;
        when(stringRedisTemplate.opsForValue()).thenReturn(values);
        when(values.get("xgj:stock:sku:" + skuId)).thenReturn("50");

        // Act
        int stock = stockRedisHelper.getStock(skuId);

        // Assert
        assertEquals(50, stock);
    }

    /**
     * 测试获取库存 - key不存在
     */
    @Test
    void getStock_shouldReturnMinusOne_whenKeyNotExists() {
        // Arrange
        Long skuId = 1L;
        when(stringRedisTemplate.opsForValue()).thenReturn(values);
        when(values.get("xgj:stock:sku:" + skuId)).thenReturn(null);

        // Act
        int stock = stockRedisHelper.getStock(skuId);

        // Assert
        assertEquals(-1, stock);
    }
}
