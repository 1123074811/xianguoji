package com.xianguoji.server.module.payment;

import com.wechat.pay.java.core.notification.RequestParam;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/pub/payment")
@RequiredArgsConstructor
public class ProviderNotifications {
    private final ObjectProvider<WechatChannel> wechat;
    private final ObjectProvider<AlipayChannel> alipay;
    private final PaymentService service;

    @PostMapping("/wechat")
    public ResponseEntity<Void> wechat(@RequestHeader("Wechatpay-Timestamp") String time,
                                       @RequestHeader("Wechatpay-Serial") String serial,
                                       @RequestHeader("Wechatpay-Nonce") String nonce,
                                       @RequestHeader("Wechatpay-Signature") String signature,
                                       @RequestBody byte[] body) {
        var wx=wechat.getIfAvailable();
        if(wx==null) return ResponseEntity.notFound().build();
        try {
            if(!time.matches("[0-9]{10}") || Math.abs(Instant.now().getEpochSecond()-Long.parseLong(time))>300)
                return ResponseEntity.badRequest().build();
            var param=new RequestParam.Builder().timestamp(time).serialNumber(serial).nonce(nonce).signature(signature)
                    .body(new String(body,java.nio.charset.StandardCharsets.UTF_8)).build();
            service.notified(wx.name(),wx.verifyNotify(param));
            return ResponseEntity.noContent().build();
        } catch(RuntimeException ex) { return ResponseEntity.badRequest().build(); }
    }

    @PostMapping(value="/alipay",produces="text/plain")
    public String alipay(@org.springframework.web.bind.annotation.RequestParam Map<String,String> fields) {
        var ali=alipay.getIfAvailable();
        if(ali==null) return "failure";
        try {
            service.notified(ali.name(),ali.verifyNotify(fields));
            return "success";
        } catch(Exception ex) { return "failure"; }
    }
}
