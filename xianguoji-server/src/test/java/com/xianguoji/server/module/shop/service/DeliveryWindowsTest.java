package com.xianguoji.server.module.shop.service;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.module.shop.entity.DeliverySetting;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryWindowsTest {
    @Test void validateServiceAreaBeforeSaving() {
        DeliveryWindows.validateArea(null);
        DeliveryWindows.validateArea(Map.of("center", List.of(120, 30), "radius", 1250));
        for (Object center : List.of(List.of(181, 0), List.of(0, -91), List.of(1), List.of(0, "1"))) {
            assertThrows(BizException.class, () -> DeliveryWindows.validateArea(Map.of("center", center, "radius", 1250)));
        }
        for (Object radius : List.of(0, -1, "0", Double.NaN, Double.POSITIVE_INFINITY)) {
            assertThrows(BizException.class, () -> DeliveryWindows.validateArea(Map.of("center", List.of(0, 0), "radius", radius)));
        }
    }

    @Test
    void skipsExpiredAndMalformedSlotsAndKeepsTheDateAcrossYearEnd() {
        DeliverySetting setting = new DeliverySetting();
        setting.setTimeSlots(List.of(
                Map.of("label","明日上午","start","09:00","end","12:00"),
                Map.of("label","今日","start","15:00","end","16:00"),
                Map.of("label","今日","start","14:00","end","15:00"),
                Map.of("label","今日","start","bad","end","16:00"),
                Map.of("label","今日","start","18:00","end","17:00")));
        var now = LocalDateTime.of(2026,12,31,14,0);
        assertEquals(List.of("2026-12-31 15:00–16:00","2027-01-01 09:00–12:00"),
                DeliveryWindows.available(setting, now));
    }

    @Test
    void unscheduledDeliveryAllowedButStaleWindowCannotFallBackToImmediate() {
        assertNull(DeliveryWindows.validate(null,null,null));
        assertThrows(BizException.class, () -> DeliveryWindows.validate(null,null,"2026-01-01 14:00–18:00"));
    }
}
