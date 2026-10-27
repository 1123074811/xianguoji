package com.xianguoji.server.common.util;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class StockRedisHelper {

    private final StringRedisTemplate stringRedisTemplate;

    private DefaultRedisScript<Long> deductScript;
    private DefaultRedisScript<Long> rollbackScript;

    @PostConstruct
    public void init() {
        deductScript = new DefaultRedisScript<>();
        deductScript.setLocation(new org.springframework.core.io.ClassPathResource("lua/stock_deduct.lua"));
        deductScript.setResultType(Long.class);

        rollbackScript = new DefaultRedisScript<>();
        rollbackScript.setLocation(new org.springframework.core.io.ClassPathResource("lua/stock_rollback.lua"));
        rollbackScript.setResultType(Long.class);
    }

    private static final String KEY_PREFIX = "xgj:stock:sku:";

    /** 预扣成功后，由整个数据库事务的最终结果决定是否补偿。 */
    public boolean reserve(Long skuId, int quantity) {
        requireTransaction();
        if (quantity <= 0) throw new IllegalArgumentException("预留库存数量必须为正数");
        if (getStock(skuId) < 0) return true;
        try {
            if (!deduct(skuId, quantity)) return false;
        } catch (RuntimeException ex) {
            // Redis 超时可能发生在扣减成功后，结果未知时不能继续使用该缓存。
            invalidateSafely(skuId);
            throw ex;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) restoreSafely(skuId, quantity);
                else if (status == STATUS_UNKNOWN) invalidateSafely(skuId);
            }
        });
        return true;
    }

    /** 取消订单的数据库库存提交后，才释放 Redis 预留库存。 */
    public void restoreAfterCommit(Long skuId, int quantity) {
        requireTransaction();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                restoreSafely(skuId, quantity);
            }
        });
    }

    private void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("库存预留与释放必须在数据库事务中执行");
        }
    }

    private void restoreSafely(Long skuId, int quantity) {
        try {
            rollback(skuId, quantity);
        } catch (RuntimeException ex) {
            // 回补结果不确定时移除缓存，后续库存判断以数据库为准。
            log.error("库存缓存回补失败，失效缓存 skuId={}", skuId, ex);
            invalidateSafely(skuId);
        }
    }

    private void invalidateSafely(Long skuId) {
        try {
            stringRedisTemplate.delete(KEY_PREFIX + skuId);
        } catch (RuntimeException ex) {
            log.error("库存缓存失效失败，需要对账 skuId={}", skuId, ex);
        }
    }

    /**
     * 设置 SKU 库存到 Redis（商品上架/库存变动时调用）
     */
    public void setStock(Long skuId, int stock) {
        stringRedisTemplate.opsForValue().set(KEY_PREFIX + skuId, String.valueOf(stock));
    }

    /**
     * Redis Lua 原子预扣库存
     *
     * @return true=扣减成功, false=库存不足
     */
    public boolean deduct(Long skuId, int quantity) {
        String key = KEY_PREFIX + skuId;
        Long result = stringRedisTemplate.execute(deductScript,
                Collections.singletonList(key),
                String.valueOf(quantity));
        boolean success = result != null && result == 1L;
        if (!success) {
            log.warn("Redis预扣库存失败: skuId={}, quantity={}", skuId, quantity);
        }
        return success;
    }

    /**
     * Redis 回滚库存（DB 写订单失败时调用）
     */
    public void rollback(Long skuId, int quantity) {
        String key = KEY_PREFIX + skuId;
        stringRedisTemplate.execute(rollbackScript,
                Collections.singletonList(key),
                String.valueOf(quantity));
        log.info("Redis库存回滚: skuId={}, quantity={}", skuId, quantity);
    }

    /**
     * 获取 Redis 中的库存值，-1 表示 key 不存在
     */
    public int getStock(Long skuId) {
        String val = stringRedisTemplate.opsForValue().get(KEY_PREFIX + skuId);
        if (val == null) return -1;
        return Integer.parseInt(val);
    }
}
