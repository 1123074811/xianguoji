package com.xianguoji.server.common.config;

import com.xianguoji.server.common.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DemoModeTest {
    @Test void disabledRejectsAllDemoOperations() {
        DemoMode mode = new DemoMode(false);
        assertThrows(BizException.class, mode::requireEnabled);
        assertThrows(BizException.class, () -> mode.requireMockRefund("MOCK"));
    }

    @Test void onlyRefundMockOrdersInDemo() {
        DemoMode mode = new DemoMode(true);
        assertDoesNotThrow(() -> mode.requireMockRefund("MOCK"));
        assertThrows(BizException.class, () -> mode.requireMockRefund("wechat"));
        assertThrows(BizException.class, () -> mode.requireMockRefund(null));
    }
}
