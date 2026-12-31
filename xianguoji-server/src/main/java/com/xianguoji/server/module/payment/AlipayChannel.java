package com.xianguoji.server.module.payment;

import com.alipay.api.*;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.xianguoji.server.module.payment.PaymentBook.invalid;

@Component
@ConditionalOnProperty(name="payment.alipay.enabled",havingValue="true")
public class AlipayChannel implements PaymentChannel {
    private final AlipayClient client;
    private final ObjectMapper json;
    private final String app, seller, notify, redirect, publicKey;
    private final boolean sandbox;

    public AlipayChannel(Environment env,ObjectMapper json) throws Exception {
        this.json=json;
        sandbox=switch(env.getRequiredProperty("payment.alipay.mode")) {
            case "sandbox" -> true;
            case "live" -> false;
            default -> throw new IllegalArgumentException("请选择支付宝沙箱或正式模式");
        };
        app=env.getRequiredProperty("payment.alipay.appid");
        seller=env.getRequiredProperty("payment.alipay.seller");
        notify=env.getRequiredProperty("payment.alipay.notify");
        redirect=env.getRequiredProperty("payment.alipay.return-url");
        if(app.isBlank() || seller.isBlank() || !notify.startsWith("https://") || !redirect.startsWith("https://"))
            throw new IllegalArgumentException("支付宝配置不完整");
        publicKey=key(env.getRequiredProperty("payment.alipay.public-key"));
        var config=new AlipayConfig();
        config.setServerUrl(sandbox?"https://openapi-sandbox.dl.alipaydev.com/gateway.do":"https://openapi.alipay.com/gateway.do");
        config.setAppId(app);
        config.setPrivateKey(key(env.getRequiredProperty("payment.alipay.private-key")));
        config.setAlipayPublicKey(publicKey);
        config.setCharset("UTF-8");
        config.setSignType("RSA2");
        config.setFormat("json");
        config.setConnectTimeout(2500);
        config.setReadTimeout(5000);
        client=new DefaultAlipayClient(config);
    }
    private static String key(String path) throws Exception {
        return Files.readString(Path.of(path)).replaceAll("-----[^-]+-----","").replaceAll("\\s+","");
    }
    public String name() { return sandbox?"SANDBOX":"ALIPAY"; }
    private static String yuan(long cents) { return BigDecimal.valueOf(cents,2).toPlainString(); }
    private static long cents(String yuan) { return PaymentBook.cents(new BigDecimal(yuan)); }

    public Result start(Request req) {
        try {
            var create=new AlipayTradeWapPayRequest();
            create.setNotifyUrl(notify);
            create.setReturnUrl(redirect+"?orderNo="+req.orderNo());
            var expire=Instant.ofEpochSecond(req.expires()).atZone(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            create.setBizContent(json.writeValueAsString(Map.of("out_trade_no",req.ref(),"seller_id",seller,
                    "subject","鲜果记订单","product_code","QUICK_WAP_WAY","total_amount",yuan(req.cents()),"time_expire",expire)));
            String url=client.pageExecute(create,"GET").getBody();
            return new Result(req.ref(),req.cents(),"","PENDING","",Map.of("url",url));
        } catch(Exception e) { throw invalid("支付宝下单未确认"); }
    }

    public Result query(Request req) {
        try {
            if(!req.parent().isEmpty()) {
                var lookup=new AlipayTradeFastpayRefundQueryRequest();
                lookup.setBizContent(json.writeValueAsString(Map.of("out_trade_no",req.parent(),"out_request_no",req.ref())));
                var ref=client.execute(lookup);
                if(!ref.isSuccess()) {
                    if("ACQ.TRADE_NOT_EXIST".equals(ref.getSubCode()) || "ACQ.REFUND_NOT_EXIST".equals(ref.getSubCode()))
                        return new Result(req.ref(),req.cents(),req.parent(),"MISSING","");
                    throw invalid("退款查询未确认");
                }
                if(!req.parent().equals(ref.getOutTradeNo()) || !req.ref().equals(ref.getOutRequestNo()))
                    throw invalid("支付宝退款单号不一致");
                if(!"REFUND_SUCCESS".equals(ref.getRefundStatus()))
                    return new Result(req.ref(),req.cents(),req.parent(),"PENDING","");
                return new Result(req.ref(),cents(ref.getRefundAmount()),req.parent(),"PAID",ref.getTradeNo());
            }
            var query=new AlipayTradeQueryRequest();
            query.setBizContent(json.writeValueAsString(Map.of("out_trade_no",req.ref())));
            var tx=client.execute(query);
            if(!tx.isSuccess()) {
                if("ACQ.TRADE_NOT_EXIST".equals(tx.getSubCode())) return new Result(req.ref(),req.cents(),"","MISSING","");
                throw invalid("交易查询未确认");
            }
            String state=switch(tx.getTradeStatus()) {
                case "TRADE_SUCCESS","TRADE_FINISHED" -> "PAID";
                case "TRADE_CLOSED" -> "CLOSED";
                default -> "PENDING";
            };
            return new Result(tx.getOutTradeNo(),cents(tx.getTotalAmount()),"",state,tx.getTradeNo());
        } catch(Exception e) { throw invalid("支付宝查单未确认"); }
    }

    public Result close(Request req) {
        Result current=query(req);
        if(current.closed() || current.paid()) return current;
        if("MISSING".equals(current.state())) {
            // A previously issued WAP link could still create a transaction before its expiry.
            if(Instant.now().getEpochSecond()<=req.expires()+60) return current;
        } else {
            try {
                var close=new AlipayTradeCloseRequest();
                close.setBizContent(json.writeValueAsString(Map.of("out_trade_no",req.ref())));
                var closed=client.execute(close);
                if(!closed.isSuccess() || !req.ref().equals(closed.getOutTradeNo())) throw invalid("关单失败");
            } catch(Exception e) { throw invalid("支付宝关单未确认"); }
        }
        return new Result(req.ref(),req.cents(),"","CLOSED","");
    }

    public Result refund(Request req) {
        try {
            var refund=new AlipayTradeRefundRequest();
            refund.setBizContent(json.writeValueAsString(Map.of("out_trade_no",req.parent(),
                    "out_request_no",req.ref(),"refund_amount",yuan(req.cents()))));
            var response=client.execute(refund);
            if(!response.isSuccess() || !req.parent().equals(response.getOutTradeNo())) throw invalid("退款未确认");
            return query(req);
        } catch(Exception e) { throw invalid("支付宝退款未确认"); }
    }

    public Result verifyNotify(Map<String,String> fields) throws AlipayApiException {
        if(!"RSA2".equals(fields.get("sign_type")) || !app.equals(fields.get("app_id"))
                || !seller.equals(fields.get("seller_id")) || !AlipaySignature.rsaCheckV1(new HashMap<>(fields),publicKey,"UTF-8","RSA2")
                || !Set.of("TRADE_SUCCESS","TRADE_FINISHED").contains(fields.get("trade_status")))
            throw invalid("支付宝通知未确认");
        return new Result(fields.get("out_trade_no"),cents(fields.get("total_amount")),"","PAID",fields.get("trade_no"));
    }
}
