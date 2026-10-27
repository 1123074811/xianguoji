package com.xianguoji.server.common.redis;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Redis 服务端能力探测
 *
 * <p>不同部署环境的 Redis 版本差异较大（例如 Windows 上的 3.x 发行版既不支持 Stream 也不支持 GEO），
 * 依赖这些命令的功能必须先探测能力，避免每个请求都抛异常刷日志。
 *
 * <p>策略：启动时按版本做一次乐观判断；运行期一旦收到 "unknown command"，
 * 由调用方调用 {@link #disableStream(String)} / {@link #disableGeo(String)} 熔断，后续不再尝试。
 * 版本探测失败时按"支持"处理，交由运行期熔断兜底，避免误禁用可用功能。
 */
@Slf4j
@Component
public class RedisCapability {

    // Spring Data Redis 的 info(section) 返回 Properties，toString 形如 "redis_version=3.0.504"；
    // 原生 INFO 文本则是 "redis_version:3.0.504"。两种格式都要兼容。
    private static final Pattern REDIS_VER = Pattern.compile("redis_version[:=](\\d+)\\.(\\d+)");
    private static final String UNKNOWN = "unknown";

    private final String version;
    private final int major;
    private final int minor;
    private final AtomicBoolean streamSupported;
    private final AtomicBoolean geoSupported;

    public RedisCapability(StringRedisTemplate redis) {
        String detected = detectVersion(redis);
        this.version = detected;
        if (UNKNOWN.equals(detected)) {
            this.major = -1;
            this.minor = -1;
        } else {
            String[] parts = detected.split("\\.");
            this.major = Integer.parseInt(parts[0]);
            this.minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
        }

        this.streamSupported = new AtomicBoolean(atLeast(5, 0));
        this.geoSupported = new AtomicBoolean(atLeast(3, 2));

        if (UNKNOWN.equals(detected)) {
            log.info("[RedisCapability] 无法探测 Redis 版本，按支持处理，运行期遇到 unknown command 将自动熔断");
        } else {
            log.info("[RedisCapability] Redis {} 检测完成：stream={} geo={}",
                    detected, streamSupported.get(), geoSupported.get());
            if (!streamSupported.get()) {
                log.warn("[RedisCapability] Redis < 5.0，Stream(XADD) 不可用，安全事件流降级为本地日志");
            }
            if (!geoSupported.get()) {
                log.warn("[RedisCapability] Redis < 3.2，GEO 不可用，自提点距离查询降级为内存计算");
            }
        }
    }

    public String getVersion() {
        return version;
    }

    /** Stream（XADD/XREAD）是否可用，需 Redis 5.0+ */
    public boolean isStreamSupported() {
        return streamSupported.get();
    }

    /** GEO（GEOADD/GEORADIUS）是否可用，需 Redis 3.2+ */
    public boolean isGeoSupported() {
        return geoSupported.get();
    }

    /** 运行期熔断：确认 Stream 不可用后不再重试 */
    public void disableStream(String reason) {
        if (streamSupported.compareAndSet(true, false)) {
            log.warn("[RedisCapability] Stream 已熔断，后续安全事件仅写本地日志。原因：{}", reason);
        }
    }

    /** 运行期熔断：确认 GEO 不可用后不再重试 */
    public void disableGeo(String reason) {
        if (geoSupported.compareAndSet(true, false)) {
            log.warn("[RedisCapability] GEO 已熔断，后续自提点距离查询走内存计算。原因：{}", reason);
        }
    }

    /** 判断异常是否为 Redis 不支持该命令 */
    public static boolean isUnsupportedCommand(Throwable e) {
        if (e == null) return false;
        Throwable cur = e;
        for (int i = 0; i < 5 && cur != null; i++) {
            String msg = cur.getMessage();
            if (msg != null && msg.toLowerCase().contains("unknown command")) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private boolean atLeast(int needMajor, int needMinor) {
        if (major < 0) return true;
        return major > needMajor || (major == needMajor && minor >= needMinor);
    }

    private static String detectVersion(StringRedisTemplate redis) {
        try {
            String info = redis.execute((org.springframework.data.redis.core.RedisCallback<String>) con -> {
                Object result = con.serverCommands().info("server");
                return result == null ? "" : result.toString();
            });
            if (info == null || info.isEmpty()) return UNKNOWN;
            Matcher m = REDIS_VER.matcher(info);
            return m.find() ? m.group(1) + "." + m.group(2) : UNKNOWN;
        } catch (Exception e) {
            log.warn("[RedisCapability] Redis 版本探测失败: {}", e.getMessage());
            return UNKNOWN;
        }
    }
}
