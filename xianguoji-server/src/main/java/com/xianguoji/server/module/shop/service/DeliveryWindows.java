package com.xianguoji.server.module.shop.service;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.shop.entity.DeliverySetting;
import com.xianguoji.server.module.user.entity.UserAddress;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;

public final class DeliveryWindows {
    public static java.math.BigDecimal fee(java.math.BigDecimal goods, DeliverySetting setting) {
        if (setting == null || (setting.getFreeAmount().signum() > 0 && goods.compareTo(setting.getFreeAmount()) >= 0))
            return java.math.BigDecimal.ZERO;
        return setting.getBaseFee();
    }

    public static java.math.BigDecimal minimum(DeliverySetting setting) {
        return setting == null || setting.getMinOrderAmount() == null
                ? java.math.BigDecimal.ZERO : setting.getMinOrderAmount();
    }

    public static void requireMinimum(java.math.BigDecimal goods, DeliverySetting setting) {
        if (goods.compareTo(minimum(setting)) < 0)
            throw new BizException(ResultCode.BIZ_ERROR, "未达到起送金额 " + minimum(setting));
    }

    private DeliveryWindows() {}

    public static List<String> available(DeliverySetting setting) {
        return available(setting, LocalDateTime.now(ZoneId.of("Asia/Shanghai")));
    }

    static List<String> available(DeliverySetting setting, LocalDateTime now) {
        if (setting == null || !(setting.getTimeSlots() instanceof List<?> slots)) return List.of();
        Set<String> windows = new TreeSet<>();
        for (Object entry : slots) {
            if (!(entry instanceof Map<?,?> slot) || !(slot.get("label") instanceof String label)
                    || !(slot.get("start") instanceof String from) || !(slot.get("end") instanceof String to)) continue;
            try {
                LocalDate date = now.toLocalDate();
                if (label.startsWith("明日") || label.startsWith("明天")) date = date.plusDays(1);
                LocalTime start = LocalTime.parse(from);
                LocalTime end = LocalTime.parse(to);
                if (start.getSecond() != 0 || end.getSecond() != 0 || start.getNano() != 0 || end.getNano() != 0
                        || !date.atTime(start).isAfter(now) || !end.isAfter(start)) continue;
                windows.add(date + " " + start + "–" + end);
            } catch (DateTimeParseException ignored) {
                // 一条无效配置不影响其余可预约时段。
            }
        }
        return List.copyOf(windows);
    }

    public static String validate(DeliverySetting ds, UserAddress addr, String time) {
        if (time != null && !time.isBlank() && !available(ds).contains(time))
            throw new BizException(ResultCode.PARAM_ERROR, "预约时段已不可用，请刷新后重新选择");
        if (ds != null) checkArea(ds, addr);
        return time == null || time.isBlank() ? null : time;
    }

    private record Circle(double longitude, double latitude, double radius) {}

    public static void validateArea(Object value) {
        if (value != null) parseArea(value);
    }

    private static Circle parseArea(Object value) {
        if (!(value instanceof Map<?,?> area)
                || !(area.get("center") instanceof List<?> center) || center.size() != 2
                || !(center.get(0) instanceof Number lng) || !(center.get(1) instanceof Number lat)
                || !Double.isFinite(lng.doubleValue()) || !Double.isFinite(lat.doubleValue())
                || Math.abs(lng.doubleValue()) > 180 || Math.abs(lat.doubleValue()) > 90
                || !(area.get("radius") instanceof Number radius)
                || !Double.isFinite(radius.doubleValue()) || radius.doubleValue() <= 0)
            throw new BizException(ResultCode.BIZ_ERROR,"请检查配送中心的经纬度和配送半径");
        return new Circle(lng.doubleValue(), lat.doubleValue(), radius.doubleValue());
    }

    private static void checkArea(DeliverySetting ds, UserAddress addr) {
        if (ds.getServiceArea() == null) return;
        var circle = parseArea(ds.getServiceArea());
        if (addr == null || addr.getLatitude() == null || addr.getLongitude() == null
                || Math.abs(addr.getLatitude().doubleValue()) > 90 || Math.abs(addr.getLongitude().doubleValue()) > 180)
            throw new BizException(ResultCode.BIZ_ERROR,"请先定位收货地址以校验配送范围，或改用自提");
        double y=Math.toRadians(addr.getLatitude().doubleValue());
        double cy=Math.toRadians(circle.latitude());
        double dx=Math.toRadians(addr.getLongitude().doubleValue() - circle.longitude());
        double a=Math.pow(Math.sin((y-cy)/2),2)+Math.cos(y)*Math.cos(cy)*Math.pow(Math.sin(dx/2),2);
        if(12742000*Math.asin(Math.sqrt(Math.min(1,a)))>circle.radius())
            throw new BizException(ResultCode.BIZ_ERROR,"超出配送范围，请更换地址或选择自提");
    }
}
