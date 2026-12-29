package com.xianguoji.server.common.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.ByteArrayInputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;

/**
 * XSS 请求包装器
 * - getParameter / getParameterValues / getHeader: 对纯文本做 HTML 实体编码
 * - getInputStream: 校验 JSON 结构、深度及体积
 * - 缓存 body 为 byte[]，避免下游再次读取流时为空
 */
public class XssHttpServletRequestWrapper extends HttpServletRequestWrapper {

    static final int MAX_BODY = 512 * 1024;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper(
            com.fasterxml.jackson.core.JsonFactory.builder()
                .streamReadConstraints(com.fasterxml.jackson.core.StreamReadConstraints.builder()
                    .maxNestingDepth(32).maxNumberLength(48).maxStringLength(65535).build())
                .build())
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    /** 缓存的请求体 */
    private byte[] cachedBody;

    public XssHttpServletRequestWrapper(HttpServletRequest request) {
        super(request);
    }

    // ==================== 参数 & Header 转义 ====================

    @Override
    public String getParameter(String name) {
        String value = super.getParameter(name);
        return cleanXss(value);
    }

    @Override
    public String[] getParameterValues(String name) {
        String[] values = super.getParameterValues(name);
        if (values == null) return null;
        String[] cleaned = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            cleaned[i] = cleanXss(values[i]);
        }
        return cleaned;
    }

    @Override
    public Map<String, String[]> getParameterMap() {
        Map<String,String[]> map = new java.util.LinkedHashMap<>();
        super.getParameterMap().forEach((key, values) -> map.put(key,
                java.util.Arrays.stream(values).map(XssHttpServletRequestWrapper::cleanXss).toArray(String[]::new)));
        return map;
    }

    @Override
    public String getHeader(String name) {
        String value = super.getHeader(name);
        // 不转义 Authorization / Content-Type 等技术头
        if ("authorization".equalsIgnoreCase(name)
                || "content-type".equalsIgnoreCase(name)
                || "accept".equalsIgnoreCase(name)) {
            return value;
        }
        return cleanXss(value);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        // 不转义技术头
        if ("authorization".equalsIgnoreCase(name)
                || "content-type".equalsIgnoreCase(name)
                || "accept".equalsIgnoreCase(name)) {
            return super.getHeaders(name);
        }
        return Collections.enumeration(
                Collections.list(super.getHeaders(name)).stream()
                        .map(XssHttpServletRequestWrapper::cleanXss)
                        .toList());
    }

    // 在进入控制器前对有长度和分块传输的 JSON 应用同一预算，不改写密码、签名或合法标点。
    int prepare() throws IOException {
        if (getContentLengthLong()>MAX_BODY) return 413;
        cachedBody = super.getInputStream().readNBytes(MAX_BODY+1);
        if (cachedBody.length>MAX_BODY) return 413;
        if (cachedBody.length==0) return 0;
        try {
            JsonNode node=OBJECT_MAPPER.readTree(cachedBody);
            return node!=null && !node.isNull() && valid(node) ? 0 : 400;
        } catch (com.fasterxml.jackson.core.JsonProcessingException | ArithmeticException | NumberFormatException ex) {
            return 400;
        }
    }

    private boolean valid(JsonNode node) {
        if (node==null || node.isMissingNode() || node.size()>500) return false;
        if (node.isNumber() && Math.abs((long)node.decimalValue().scale())>16) return false;
        if (node.isTextual() && node.textValue().indexOf(0)>=0) return false;
        for (var it=node.fieldNames();it.hasNext();) if (it.next().length()>128) return false;
        for (JsonNode child:node) if (!valid(child)) return false;
        return true;
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
        if (cachedBody==null) return super.getInputStream();
        byte[] body = cachedBody;
        ByteArrayInputStream bais = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() { return bais.available() == 0; }
            @Override
            public boolean isReady() { return true; }
            @Override
            public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
            @Override
            public int read() { return bais.read(); }
            @Override
            public int read(byte[] b, int off, int len) { return bais.read(b, off, len); }
        };
    }

    @Override
    public BufferedReader getReader() throws IOException {
        if (cachedBody == null) return super.getReader();
        String encoding = getCharacterEncoding();
        return new BufferedReader(new InputStreamReader(getInputStream(),
                encoding == null ? StandardCharsets.UTF_8.name() : encoding));
    }

    // ==================== XSS 清洗核心 ====================

    /**
     * 对普通文本做 HTML 实体编码，防止 XSS
     * 转义 < > "（防 HTML 标签注入与属性闭合）
     *
     * 注意：故意不转义 & ' /，原因：
     * - / 编码会破坏 URL（imageUrl/avatar）、日期 "2024/01/01"、地址中的 "/"
     * - & 编码会与 querystring/已转义文本叠加导致双重转义
     * - ' 在 JSON / SQL 参数化场景下不构成 XSS 风险
     * 输出时仍应按 HTML、属性和 URL 等上下文处理；
     * 富文本内容仍由 RichTextSanitizer (Jsoup) 二次清洗。
     */
    public static String cleanXss(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        // 快速路径：无危险字符则直接返回原值，避免对 URL/JSON 数据无谓改写
        boolean dirty = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '<' || c == '>' || c == '"') { dirty = true; break; }
        }
        if (!dirty) return value;

        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
