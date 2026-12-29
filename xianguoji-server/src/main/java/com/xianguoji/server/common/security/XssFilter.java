package com.xianguoji.server.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.Locale;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class XssFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!request.getRequestURI().startsWith("/api/")) {
            chain.doFilter(request,response);
            return;
        }
        String type=String.valueOf(request.getContentType()).toLowerCase(Locale.ROOT).split(";",2)[0].trim();
        boolean upload=type.equals("multipart/form-data");
        if (!upload && request.getContentLengthLong()>XssHttpServletRequestWrapper.MAX_BODY) {
            reject(response,413);
            return;
        }
        if (!upload && !validQuery(request)) {
            reject(response,400);
            return;
        }
        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);
        if (type.equals("application/json") || type.endsWith("+json")) {
            int status=wrapper.prepare();
            if (status!=0) {
                reject(response,status);
                return;
            }
        }
        chain.doFilter(upload?request:wrapper,response);
    }

    private boolean validQuery(HttpServletRequest request) {
        var params=request.getParameterMap();
        if (params.size()>100) return false;
        for (var entry:params.entrySet()) {
            String key=entry.getKey();
            int max=switch(key) {
                case "page","pageNum" -> 1000000;
                case "size","pageSize" -> 100;
                default -> 0;
            };
            String[] values=entry.getValue();
            if (key.length()>100 || values.length>200 || (max>0 && values.length!=1)) return false;
            for (String value:values) {
                if (value.length()>2048 || value.indexOf(0)>=0) return false;
                if ((key.equals("q")||key.equals("keyword")) && value.length()>128) return false;
                if (max>0 && (!value.matches("[1-9][0-9]{0,6}") || Integer.parseInt(value)>max)) return false;
            }
        }
        return true;
    }

    private void reject(HttpServletResponse response,int status) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        String message=status==413?"请求内容过大":"请检查请求格式、页码或字段长度";
        response.getWriter().write("{\"code\":4000,\"msg\":\""+message+"\",\"data\":null}");
    }
}
