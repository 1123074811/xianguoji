package com.xianguoji.server.module.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Internal, offline classifier. The only allowed response is a scored label. */
@Component
public class IntentModel {
    public enum Label {
        ORDER("订单进度"), REFUND("退款进度"), HOURS("营业时间"), PICKUP("自提点"),
        DELIVERY("配送与自提"), COUPON("优惠券"), PRODUCT("推荐水果"), UNKNOWN("");
        public final String question;
        Label(String question) { this.question=question; }
    }
    public record Prediction(Label intent, Double score, String version) {}
    public record Result(String outcome, Prediction prediction) {}
    private static final ObjectMapper JSON=new ObjectMapper()
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    @Value("${CHAT_INTENT_URL:}") private String url;
    @Value("${CHAT_INTENT_TIMEOUT_MS:1500}") private int timeout;

    public boolean configured() { return "http://intent:8000/intent".equals(url); }

    // Reject unknown terms, names, locations, numbers, identifiers and free-form text.
    private static final Pattern SAFE=Pattern.compile(
            "(?:我|你|他|们|的|小哥|骑手|快递|包裹|东西|单|现在|刚|买|还|有|在|到|拿|去|取|寄|送|货|家|店|上门|"
            +"出发|进度|自己|领|来|了|没有|没|吗|呢|呀|啊|能|不|啥|什么|时候|几时|几|点|今天|晚上|明天|打烊|"
            +"营业|接|开始|开|关|结束|早上|上午|下午|中午|哪|里|儿|个|怎么|使|用|钱|退|账|回|笔|"
            +"满|收费|收|多少|免费|费用|加|运|抵用券|代金券|张|好|吃|帮|挑|值得|看|选|可以|想|请|问|"
            +"这|那|吧|嘛|啦|哦|哈|钟|早|晚|邮费|要|付|得|路上|已经|快|为啥|是不是|咱|半|分|下|出|算|？|！|，|。|\\?|!| )++");

    private static final Pattern SHOPPING=Pattern.compile(
            "(?:我)?(?:想|要)?(?:挑|买|选)([一二两三四五六七八九十1-9])(?:盒|份|箱)[，, ]?(?:总共|合计|一共|总价|加起来)(?:不超|不超过|最多)?([1-9][0-9]{0,2})(?:元|块)(?:以内)?[，, ]?(.{2,25})");

    // Never send even the validated numbers to the encoder.
    static String input(String text) {
        if (text==null || text.length()>60) return null;
        var m=SHOPPING.matcher(text);
        String query=m.matches()?m.group(3):text;
        return SAFE.matcher(query).matches()?query:null;
    }

    static String question(Label label,String text) {
        var m=SHOPPING.matcher(text);
        if (!m.matches()) return label.question;
        return label==Label.PRODUCT ? "推荐"+m.group(1)+"份总价"+m.group(2)+"元以内的水果" : "";
    }

    static boolean safe(String text) {
        return input(text)!=null;
    }

    static Result parse(byte[] data) {
        try {
            if (data.length>512) return new Result("INVALID",null);
            var p=JSON.readValue(data,Prediction.class);
            if (p.intent()!=null && p.score()!=null && Double.isFinite(p.score()) && Math.abs(p.score())<=1
                    && "bge-zh-small-75c43b0-v1".equals(p.version())) {
                return new Result(p.intent()==Label.UNKNOWN || p.score()<0.70 ? "UNCERTAIN":"MATCH",p);
            }
        } catch (Exception ignored) { /* Never record response bytes. */ }
        return new Result("INVALID",null);
    }

    public Result predict(String text) {
        if (!configured() || !safe(text)) return new Result("RESTRICTED",null);
        HttpURLConnection connection=null;
        try {
            connection=(HttpURLConnection) URI.create(url).toURL().openConnection(Proxy.NO_PROXY);
            connection.setInstanceFollowRedirects(false);
            int limit=Math.max(100,Math.min(3000,timeout));
            connection.setConnectTimeout(limit);
            connection.setReadTimeout(limit);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","text/plain; charset=UTF-8");
            try (var out=connection.getOutputStream()) { out.write(input(text).getBytes(StandardCharsets.UTF_8)); }
            if (connection.getResponseCode()!=200) return new Result("UNAVAILABLE",null);
            try (var in=connection.getInputStream()) { return parse(in.readNBytes(513)); }
        } catch (SocketTimeoutException ex) { return new Result("TIMEOUT",null); }
        catch (Exception ex) { return new Result("UNAVAILABLE",null); }
        finally { if (connection!=null) connection.disconnect(); }
    }
}
