package com.xianguoji.server.module.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xianguoji.server.common.config.DemoMode;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

@Component
public class MockChannel implements PaymentChannel {
    private final ObjectMapper json;
    private final String url;
    private final String key;
    private final DemoMode demo;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    public MockChannel(ObjectMapper json, DemoMode demo, @Value("${payment.mock.url:}") String url,
                       @Value("${payment.secret:}") String key) {
        this.json=json;
        this.demo=demo;
        this.url=url;
        this.key=key;
    }
    public String name() { return "MOCK"; }
    public boolean available() { return demo.enabled() && !url.isBlank() && key.length()>=32; }
    private byte[] sign(String kind, String ts, byte[] data) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        mac.update((kind+"\n"+ts+"\n").getBytes(StandardCharsets.UTF_8));
        return mac.doFinal(data);
    }
    private static BizException failure() {
        return new BizException(ResultCode.BIZ_ERROR,"模拟渠道暂未确认，请稍后查看支付记录");
    }
    public Result verify(String ts,String signature,byte[] body) {
        try {
            if (!available() || !ts.matches("[0-9]{10}") || Math.abs(Instant.now().getEpochSecond()-Long.parseLong(ts))>120
                || !MessageDigest.isEqual(sign("notify",ts,body),HexFormat.of().parseHex(signature))) throw failure();
            return result(json.readTree(body));
        } catch(Exception invalid) {
            throw new BizException(ResultCode.ACCESS_DENIED);
        }
    }
    private JsonNode send(String op,Request req) {
        if (!available()) throw failure();
        try {
            String ts=Long.toString(Instant.now().getEpochSecond());
            String nonce=UUID.randomUUID().toString();
            byte[] body=json.writeValueAsBytes(Map.of("op",op,"ref",req.ref(),"cents",req.cents(),
                    "parent",req.parent(),"nonce",nonce));
            var request=HttpRequest.newBuilder(URI.create(url+"/wallet")).timeout(Duration.ofSeconds(4))
                    .header("Content-Type","application/json").header("X-Time",ts)
                    .header("X-Signature",HexFormat.of().formatHex(sign("request",ts,body)))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofByteArray());
            if(response.statusCode()!=200 || !MessageDigest.isEqual(sign("response",ts,response.body()),
                    HexFormat.of().parseHex(response.headers().firstValue("X-Signature").orElseThrow()))) throw failure();
            var answer=json.readTree(response.body());
            if(!nonce.equals(answer.path("nonce").asText())) throw failure();
            return answer;
        } catch(Exception e) {
            if(e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw failure();
        }
    }
    private Result result(JsonNode n) {
        return new Result(n.get("ref").asText(),n.get("cents").longValue(),n.get("parent").asText(),
                n.get("state").asText(),n.get("trade").asText());
    }
    public Result start(Request req) { return result(send("pay",req)); }
    public Result query(Request req) { return result(send("query",req)); }
    public Result close(Request req) { return result(send("close",req)); }
    public Result refund(Request req) { return result(send("refund",req)); }
    public List<Result> bill() {
        List<Result> rows=new ArrayList<>();
        String last="";
        while(true) {
            var page=send("bill",new Request(last,0)).get("rows");
            page.forEach(row->rows.add(result(row)));
            if(page.size()<500) return rows;
            last=rows.get(rows.size()-1).ref();
        }
    }
}
