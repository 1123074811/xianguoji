package com.xianguoji.server.common.config;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 仅本机演示和隔离测试显式开启，不能把测试支付结果写到其他渠道的订单。 */
@Component
public class DemoMode {
    private final boolean enabled;

    public DemoMode(@Value("${xianguoji.demo.enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    public boolean enabled() { return enabled; }

    public void requireEnabled() {
        if (!enabled) throw new BizException(ResultCode.BIZ_ERROR, "演示通道已关闭，真实通道尚未接入");
    }

    public void requireMockRefund(String method) {
        requireEnabled();
        if (!"MOCK".equalsIgnoreCase(method)) {
            throw new BizException(ResultCode.BIZ_ERROR, "非模拟支付订单不能使用模拟退款");
        }
    }
}
