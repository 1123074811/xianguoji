package com.xianguoji.server.common.cache;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xianguoji.server.common.redis.RedisCapability;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.shop.entity.PickupPoint;
import com.xianguoji.server.module.shop.mapper.PickupPointMapper;
import com.xianguoji.server.module.shop.vo.PickupPointVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class PickupGeoService {

    private final StringRedisTemplate stringRedisTemplate;
    private final PickupPointMapper pickupPointMapper;
    private final RedisCapability redisCapability;

    private static final String GEO_KEY = "xgj:geo:pickup";
    private static final double EARTH_RADIUS_KM = 6371.0;

    /**
     * 初始化/重建 GEO 索引（自提点增删改时调用）
     * Redis 不支持 GEO 时直接跳过，由 {@link #sortByDistance} 走内存计算兜底。
     */
    public void rebuildGeoIndex() {
        if (!redisCapability.isGeoSupported()) {
            log.debug("[PickupGeo] Redis 不支持 GEO，跳过索引重建，距离查询走内存计算");
            return;
        }
        try {
            stringRedisTemplate.delete(GEO_KEY);
            List<PickupPoint> points = pickupPointMapper.selectList(null);
            GeoOperations<String, String> geoOps = stringRedisTemplate.opsForGeo();
            int added = 0;
            for (PickupPoint p : points) {
                if (p.getLongitude() != null && p.getLatitude() != null
                        && p.getStatus() != null && p.getStatus() == 1) {
                    geoOps.add(GEO_KEY,
                            new GeoLocation<>(String.valueOf(p.getId()),
                                    new Point(p.getLongitude().doubleValue(), p.getLatitude().doubleValue())));
                    added++;
                }
            }
            log.info("[PickupGeo] GEO索引重建完成, 共 {} 个自提点（写入 {} 个）", points.size(), added);
        } catch (Exception e) {
            if (RedisCapability.isUnsupportedCommand(e)) {
                redisCapability.disableGeo(e.getMessage());
            } else {
                log.warn("[PickupGeo] GEO索引重建失败，后续走内存计算: {}", e.getMessage());
            }
        }
    }

    /**
     * 按距离排序返回自提点列表
     *
     * @param lng 用户经度
     * @param lat 用户纬度
     * @param radiusKm 搜索半径(km)，默认 50
     * @return 按距离升序排列的自提点
     */
    public List<PickupPointVO> sortByDistance(double lng, double lat, double radiusKm) {
        if (!Double.isFinite(lng) || !Double.isFinite(lat) || !Double.isFinite(radiusKm)
                || Math.abs(lng) > 180 || Math.abs(lat) > 90 || radiusKm <= 0) {
            throw new BizException(ResultCode.PARAM_ERROR, "经纬度或搜索半径无效");
        }
        if (!redisCapability.isGeoSupported()) {
            return sortByDistanceInMemory(lng, lat, radiusKm);
        }

        GeoOperations<String, String> geoOps = stringRedisTemplate.opsForGeo();
        Circle within = new Circle(new Point(lng, lat), new Distance(radiusKm, Metrics.KILOMETERS));
        RedisGeoCommands.GeoRadiusCommandArgs args = RedisGeoCommands.GeoRadiusCommandArgs
                .newGeoRadiusArgs().includeDistance().sortAscending();

        GeoResults<GeoLocation<String>> results;
        try {
            results = geoOps.radius(GEO_KEY, within, args);
            if (results == null || results.getContent().isEmpty()) {
                // GEO 无数据 → 重建索引后重试
                rebuildGeoIndex();
                results = geoOps.radius(GEO_KEY, within, args);
            }
        } catch (Exception e) {
            if (RedisCapability.isUnsupportedCommand(e)) {
                redisCapability.disableGeo(e.getMessage());
            } else {
                log.warn("[PickupGeo] GEO 查询失败，降级为内存计算: {}", e.getMessage());
            }
            return sortByDistanceInMemory(lng, lat, radiusKm);
        }

        List<PickupPointVO> list = new ArrayList<>();
        if (results != null) {
            for (var r : results.getContent()) {
                String idStr = r.getContent().getName();
                double distanceKm = r.getDistance().getValue();
                Long id = Long.valueOf(idStr);
                PickupPoint p = pickupPointMapper.selectById(id);
                if (p != null && Integer.valueOf(1).equals(p.getStatus())) {
                    list.add(toVo(p, distanceKm));
                }
            }
        }
        return list;
    }

    /**
     * 兜底方案：从数据库取启用中的自提点，按 Haversine 距离在内存中排序。
     * 自提点数量有限，全量计算的开销可忽略。
     */
    private List<PickupPointVO> sortByDistanceInMemory(double lng, double lat, double radiusKm) {
        List<PickupPoint> points = pickupPointMapper.selectList(
                new LambdaQueryWrapper<PickupPoint>().eq(PickupPoint::getStatus, 1));
        List<PickupPointVO> list = new ArrayList<>();
        for (PickupPoint p : points) {
            if (!Integer.valueOf(1).equals(p.getStatus()) || p.getLongitude() == null || p.getLatitude() == null
                    || Math.abs(p.getLongitude().doubleValue()) > 180 || Math.abs(p.getLatitude().doubleValue()) > 90) continue;
            double km = haversine(lng, lat, p.getLongitude().doubleValue(), p.getLatitude().doubleValue());
            if (km <= radiusKm) {
                list.add(toVo(p, km));
            }
        }
        list.sort(Comparator.comparingDouble(PickupPointVO::getDistance));
        return list;
    }

    private PickupPointVO toVo(PickupPoint p, double distanceKm) {
        return PickupPointVO.builder()
                .id(p.getId())
                .name(p.getName())
                .address(p.getAddress())
                .phone(p.getPhone())
                .businessHours(p.getBusinessHours())
                .longitude(p.getLongitude())
                .latitude(p.getLatitude())
                .distance(Math.round(distanceKm * 1000.0) / 1000.0)
                .build();
    }

    private static double haversine(double lng1, double lat1, double lng2, double lat2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return EARTH_RADIUS_KM * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
    }
}
