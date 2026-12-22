package com.xianguoji.server.common.service;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xianguoji.server.common.redis.RedisCapability;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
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
    private boolean ready;

    private static final String STREAM = "xgj:sec:events";
    private static final String GROUP = "sec-alerter";
    private static final String ATTEMPTS = STREAM + ":attempts";
    private static final String FAILED = STREAM + ":failed";
    private static final int MAX_ATTEMPTS = 3;
    private static final ObjectMapper JSON = new ObjectMapper();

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
        ensureGroup();
    }

    private void ensureGroup() {
        try {
            redis.opsForStream().createGroup(STREAM, ReadOffset.from("0-0"), GROUP);
            ready = true;
        } catch (Exception e) {
            if (hasError(e, "BUSYGROUP")) {
                ready = true;
            } else if (RedisCapability.isUnsupportedCommand(e)) {
                redisCapability.disableStream(e.getMessage());
            } else {
                log.warn("[S-17] 消费者组创建失败，下次轮询重试");
            }
        }
    }

    private static boolean hasError(Throwable error, String code) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause.getMessage() != null && cause.getMessage().contains(code)) return true;
        }
        return false;
    }

    /**
     * 每 10 秒拉取未处理事件
     */
    @Scheduled(fixedDelay = 10_000, initialDelay = 30_000)
    public void poll() {
        if (!redisCapability.isStreamSupported()) return;
        try {
            if (!ready) ensureGroup();
            if (!ready) return;
            // 用相同的消费者名恢复上次未确认的消息，再读取新消息。
            consume(ReadOffset.from("0-0"));
            consume(ReadOffset.lastConsumed());
        } catch (Exception e) {
            if (hasError(e, "NOGROUP")) {
                ready = false;
            } else if (RedisCapability.isUnsupportedCommand(e)) {
                redisCapability.disableStream(e.getMessage());
            } else {
                log.error("[S-17] poll error: {}", e.getMessage());
            }
        }
    }

    private void consume(ReadOffset offset) {
        List<MapRecord<String, Object, Object>> records = redis.opsForStream().read(
                Consumer.from(GROUP, "alerter"), StreamReadOptions.empty().count(20),
                StreamOffset.create(STREAM, offset));
        if (records == null) return;
        for (var record : records) {
            var body = record.getValue();
            String id = record.getId().getValue();
            String type = String.valueOf(body.get("type"));
            if (isHighRisk(type)) {
                if (webhookUrl == null || webhookUrl.isBlank()) {
                    // 未配置推送时只记录事件。已失败的告警保留待处理，待配置恢复后继续。
                    if (Boolean.TRUE.equals(redis.opsForHash().hasKey(ATTEMPTS, id))) continue;
                    log.warn("[S-17] 未配置 webhook，仅记录事件 id={} type={}", id, type);
                } else if (!sendAlert(type, String.valueOf(body.getOrDefault("detail", "")))) {
                    Long attempts = redis.opsForHash().increment(ATTEMPTS, id, 1L);
                    log.warn("[S-17] 推送失败 id={} type={} attempts={}", id, type, attempts);
                    if (attempts == null || attempts < MAX_ATTEMPTS) continue;
                    // 只有失败事件已持久化，才允许确认原消息。
                    var failed = new java.util.HashMap<>(body);
                    failed.put("sourceId", id);
                    failed.put("attempts", attempts.toString());
                    if (redis.opsForStream().add(FAILED, failed) == null) continue;
                    log.error("[S-17] 告警已转入失败队列 id={} type={}", id, type);
                }
            }
            redis.opsForStream().acknowledge(STREAM, GROUP, record.getId());
            if (isHighRisk(type)) redis.opsForHash().delete(ATTEMPTS, id);
        }
    }

    private boolean isHighRisk(String type) {
        return switch (type) {
            case "IDOR_ATTEMPT", "UPLOAD_MISMATCH", "BRUTE_FORCE", "TOKEN_TAMPER",
                 "SSRF_BLOCKED", "IP_BANNED" -> true;
            default -> false;
        };
    }

    private boolean sendAlert(String type, String detail) {
        try {
            String text = "[鲜果记安全告警] " + type + " - " + detail;
            String payload = JSON.writeValueAsString(Map.of("msgtype", "text", "text", Map.of("content", text)));
            try (HttpResponse response = HttpRequest.post(webhookUrl).timeout(5000)
                    .body(payload, "application/json").execute()) {
                if (!response.isOk()) return false;
                String result = response.body();
                if (result == null || result.isBlank() || "ok".equalsIgnoreCase(result.trim())) return true;
                JsonNode json = JSON.readTree(result);
                for (String field : List.of("errcode", "code", "StatusCode")) {
                    if (json.has(field)) return "0".equals(json.get(field).asText());
                }
                return json.path("success").asBoolean(false);
            }
        } catch (Exception e) {
            // 异常消息可能包含 webhook 密钥。
            log.warn("[S-17] webhook 请求失败 type={} error={}", type, e.getClass().getSimpleName());
            return false;
        }
    }
}
