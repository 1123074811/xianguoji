package com.xianguoji.server.module.payment;

import com.wechat.pay.java.core.RSAPublicKeyConfig;
import com.wechat.pay.java.core.exception.ServiceException;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.*;
import com.wechat.pay.java.service.payments.model.Transaction;
import com.wechat.pay.java.service.refund.RefundService;
import com.wechat.pay.java.service.refund.model.AmountReq;
import com.wechat.pay.java.service.refund.model.CreateRequest;
import com.wechat.pay.java.service.refund.model.QueryByOutRefundNoRequest;
import com.wechat.pay.java.service.refund.model.Refund;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.Map;
import static com.xianguoji.server.module.payment.PaymentBook.invalid;

@Component
@ConditionalOnProperty(name="payment.wechat.enabled",havingValue="true")
public class WechatChannel implements PaymentChannel {
    private final String app, merchant, notify;
    private final JsapiServiceExtension payments;
    private final RefundService refunds;
    private final NotificationParser parser;

    public WechatChannel(Environment env) {
        app=env.getRequiredProperty("xianguoji.wechat.appid");
        merchant=env.getRequiredProperty("payment.wechat.merchant");
        notify=env.getRequiredProperty("payment.wechat.notify");
        if(app.isBlank() || merchant.isBlank() || !notify.startsWith("https://"))
            throw new IllegalArgumentException("微信支付配置不完整");
        var config=new RSAPublicKeyConfig.Builder().merchantId(merchant)
                .merchantSerialNumber(env.getRequiredProperty("payment.wechat.serial"))
                .privateKeyFromPath(env.getRequiredProperty("payment.wechat.private-key"))
                .publicKeyFromPath(env.getRequiredProperty("payment.wechat.public-key"))
                .publicKeyId(env.getRequiredProperty("payment.wechat.public-key-id"))
                .apiV3Key(env.getRequiredProperty("payment.wechat.api-v3-key")).build();
        payments=new JsapiServiceExtension.Builder().config(config).build();
        refunds=new RefundService.Builder().config(config).build();
        parser=new NotificationParser(config);
    }
    public String name() { return "WECHAT"; }

    public Result start(Request req) {
        var request=new PrepayRequest();
        request.setAppid(app);
        request.setMchid(merchant);
        request.setDescription("鲜果记订单");
        request.setOutTradeNo(req.ref());
        request.setNotifyUrl(notify);
        request.setTimeExpire(Instant.ofEpochSecond(req.expires()).toString());
        var payer=new Payer();
        payer.setOpenid(req.openid());
        request.setPayer(payer);
        var amount=new Amount();
        amount.setTotal(Math.toIntExact(req.cents()));
        amount.setCurrency("CNY");
        request.setAmount(amount);
        var response=payments.prepayWithRequestPayment(request);
        return new Result(req.ref(),req.cents(),"","PENDING","",Map.of(
                "timeStamp",response.getTimeStamp(),"nonceStr",response.getNonceStr(),
                "package",response.getPackageVal(),"paySign",response.getPaySign()));
    }
    public Result query(Request req) {
        try {
            if(!req.parent().isEmpty()) {
                var lookup=new QueryByOutRefundNoRequest();
                lookup.setOutRefundNo(req.ref());
                return refundResult(req,refunds.queryByOutRefundNo(lookup));
            }
            var lookup=new QueryOrderByOutTradeNoRequest();
            lookup.setMchid(merchant);
            lookup.setOutTradeNo(req.ref());
            return verified(payments.queryOrderByOutTradeNo(lookup));
        } catch(ServiceException e) {
            if("ORDER_NOT_EXIST".equals(e.getErrorCode()) || "RESOURCE_NOT_EXISTS".equals(e.getErrorCode()))
                return new Result(req.ref(),req.cents(),req.parent(),"MISSING","");
            throw e;
        }
    }
    private Result verified(Transaction tx) {
        if(!app.equals(tx.getAppid()) || !merchant.equals(tx.getMchid()) || !"CNY".equals(tx.getAmount().getCurrency()))
            throw invalid("微信支付商户或币种不符");
        String state=switch(tx.getTradeState()) {
            case SUCCESS -> "PAID";
            case CLOSED -> "CLOSED";
            default -> "PENDING";
        };
        return new Result(tx.getOutTradeNo(),tx.getAmount().getTotal(),"",state,tx.getTransactionId());
    }

    public Result verifyNotify(RequestParam param) {
        return verified(parser.parse(param,Transaction.class));
    }

    public Result close(Request req) {
        var current=query(req);
        if(current.paid() || current.closed()) return current;
        if("MISSING".equals(current.state())) {
            if(Instant.now().getEpochSecond()<=req.expires()+60) return current;
        } else {
            var close=new CloseOrderRequest();
            close.setOutTradeNo(req.ref());
            close.setMchid(merchant);
            payments.closeOrder(close);
        }
        return new Result(req.ref(),req.cents(),"","CLOSED","");
    }

    public Result refund(Request req) {
        var create=new CreateRequest();
        create.setOutTradeNo(req.parent());
        create.setOutRefundNo(req.ref());
        var amount=new AmountReq();
        amount.setTotal(req.total());
        amount.setRefund(req.cents());
        amount.setCurrency("CNY");
        create.setAmount(amount);
        return refundResult(req,refunds.create(create));
    }
    private Result refundResult(Request req,Refund refund) {
        if(!req.parent().equals(refund.getOutTradeNo()) || !req.ref().equals(refund.getOutRefundNo())
                || !"CNY".equals(refund.getAmount().getCurrency()) || req.total()!=refund.getAmount().getTotal()
                || req.cents()!=refund.getAmount().getRefund()) throw invalid("微信退款结果不匹配");
        return new Result(req.ref(),req.cents(),req.parent(),
                "SUCCESS".equals(refund.getStatus().name())?"PAID":"PENDING",refund.getRefundId());
    }
}
