package com.xianguoji.server.common.util;

import jakarta.servlet.http.HttpServletRequest;

/** 仅使用容器核实的连接地址。代理部署在容器层配置受信任的代理地址。 */
public final class IpUtil {
    private IpUtil() {}
    public static String getClientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
