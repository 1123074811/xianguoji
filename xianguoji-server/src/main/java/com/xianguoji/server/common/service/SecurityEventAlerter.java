package com.xianguoji.server.common.service;

import cn.hutool.http.HttpUtil;
import com.xianguoji.server.common.redis.RedisCapability;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * S-17: 安全事件告警消费者
 * - 从 Redis Stream (xgj:sec:events) 消费事件
 * - 高危事件推送钉钉/飞书 webhook
 *
 * <p>Stream 能力由 {@link RedisCapability} 统一判定，与写入侧保持一致；
 * Redis < 5.0 时自动禁用，不再产生无意义的异常。
 */
@Slf4j
@Component
public class SecurityEventAlerter {

    private final StringRedisTemplate redis;
    private final RedisCapability redisCapability;
    private final String webhookUrl;

    private static final String STREAM = "xgj:sec:events";
    private static final String GROUP = "sec-alerter";

    public SecurityEventAlerter(StringRedisTemplate redis,
                                RedisCapability redisCapability,
                                @Value("${xianguoji.security.alert-webhook:}") String webhookUrl) {
        this.redis = redis;
        this.redisCapability = redisCapability;
        this.webhookUrl = webhookUrl;
        if (!redisCapability.isStreamSupported()) {
            log.warn("[S-17] Redis Stream 不可用，安全事件告警已禁用");
            return;
        }
        // 创建消费者组（幂等）
        try {
            redis.opsForStream().createGroup(STREAM, GROUP);
        } catch (Exception e) {
            if (RedisCapability.isUnsupportedCommand(e)) {
                redisCapability.disableStream(e.getMessage());
            } else {
                log.warn("[S-17] 消费者组创建失败（可能已存在）: {}", e.getMessage());
            }
        }
    }

    /**
     * 每 10 秒拉取未处理事件
     */
    @Scheduled(fixedDelay = 10_000, initialDelay = 30_000)
    public void poll() {
        if (!redisCapability.isStreamSupported()) return;
        try {
            List<MapRecord<String, Object, Object>> records =
                    redis.opsForStream().read(Consumer.from(GROUP, "alerter"),
                            StreamOffset.create(STREAM, ReadOffset.lastConsumed()));
            if (records == null || records.isEmpty()) return;

            for (MapRecord<String, Object, Object> record : records) {
                Map<Object, Object> body = record.getValue();
                String type = String.valueOf(body.getOrDefault("type", "UNKNOWN"));
                String detail = String.valueOf(body.getOrDefault("detail", ""));

                // 高危事件推送 webhook
                if (isHighRisk(type)) {
                    sendAlert(type, detail);
                }
                // ACK
                redis.opsForStream().acknowledge(STREAM, GROUP, record.getId());
            }
        } catch (Exception e) {
            if (RedisCapability.isUnsupportedCommand(e)) {
                redisCapability.disableStream(e.getMessage());
            } else {
                log.error("[S-17] poll error: {}", e.getMessage());
            }
        }
    }

    private boolean isHighRisk(String type) {
        return switch (type) {
            case "IDOR_ATTEMPT", "UPLOAD_MISMATCH", "BRUTE_FORCE", "TOKEN_TAMPER",
                 "SSRF_BLOCKED", "IP_BANNED" -> true;
            default -> false;
        };
    }

    private void sendAlert(String type, String detail) {
        if (webhookUrl == null || webhookUrl.isBlank()) {
            log.warn("[S-17] 无告警webhook配置，跳过推送: type={}", type);
            return;
        }
        try {
            String payload = """
                    {"msgtype":"text","text":{"content":"[鲜果记安全告警] %s - %s"}}
                    """.formatted(type, detail);
            HttpUtil.post(webhookUrl, payload, 5000);
            log.info("[S-17] 告警已推送: type={}", type);
        } catch (Exception e) {
            log.error("[S-17] webhook推送失败: {}", e.getMessage());
        }
    }
}
