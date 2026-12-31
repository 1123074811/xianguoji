package com.xianguoji.server.module.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xianguoji.server.common.config.DemoMode;
import com.xianguoji.server.common.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

/** No network requests. Each test uses temporary signing keys unrelated to any merchant. */
class ProviderConfigTest {
    @TempDir Path directory;

    private KeyPair keys(String name) throws Exception {
        var generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair=generator.generateKeyPair();
        var encoder=Base64.getMimeEncoder(64,new byte[]{10});
        Files.writeString(directory.resolve(name+".key"),"-----BEGIN PRIVATE KEY-----\n"
                +encoder.encodeToString(pair.getPrivate().getEncoded())+"\n-----END PRIVATE KEY-----\n");
        Files.writeString(directory.resolve(name+".pub"),"-----BEGIN PUBLIC KEY-----\n"
                +encoder.encodeToString(pair.getPublic().getEncoded())+"\n-----END PUBLIC KEY-----\n");
        return pair;
    }

    @Test void sandboxCreatesWapLinkAndChecksSignedReceiptOffline() throws Exception {
        keys("app");
        var platform=keys("provider");
        var env=new MockEnvironment().withProperty("payment.alipay.mode","sandbox")
                .withProperty("payment.alipay.appid","testapp").withProperty("payment.alipay.seller","testseller")
                .withProperty("payment.alipay.notify","https://example.invalid/api/pub/payment/alipay")
                .withProperty("payment.alipay.return-url","https://example.invalid/#/pagesB/cashier/index")
                .withProperty("payment.alipay.public-key",directory.resolve("provider.pub").toString())
                .withProperty("payment.alipay.private-key",directory.resolve("app.key").toString());
        var provider=new AlipayChannel(env,new ObjectMapper());
        assertEquals("SANDBOX",provider.name());
        assertThrows(IllegalStateException.class,()->new PaymentBook(null,List.of(provider),new DemoMode(false),false));
        var started=provider.start(new PaymentChannel.Request("order001",1701,"",0,null,"XG123",Instant.now().getEpochSecond()+600));
        assertFalse(started.paid());
        URI url=URI.create(started.launch().get("url"));
        assertEquals("https",url.getScheme());
        assertEquals("openapi-sandbox.dl.alipaydev.com",url.getHost());
        String query=URLDecoder.decode(url.getRawQuery(),UTF_8);
        assertTrue(query.contains("\"total_amount\":\"17.01\""));
        assertTrue(query.contains("sign="));
        assertTrue(query.contains("cashier/index?orderNo=XG123"));

        var fields=new TreeMap<>(Map.of("app_id","testapp","seller_id","testseller",
                "trade_status","TRADE_SUCCESS","out_trade_no","order001","trade_no","trade001","total_amount","17.01"));
        String signed=fields.entrySet().stream().map(e->e.getKey()+"="+e.getValue()).collect(Collectors.joining("&"));
        Signature signer=Signature.getInstance("SHA256withRSA");
        signer.initSign(platform.getPrivate());
        signer.update(signed.getBytes(UTF_8));
        fields.put("sign_type","RSA2");
        fields.put("sign",Base64.getEncoder().encodeToString(signer.sign()));
        assertEquals(new PaymentChannel.Result("order001",1701,"","PAID","trade001"),provider.verifyNotify(fields));
        fields.put("total_amount","17.02");
        assertThrows(BizException.class,()->provider.verifyNotify(fields));
        fields.put("seller_id","different");
        assertThrows(BizException.class,()->provider.verifyNotify(fields));
    }

    @Test void wechatCanLoadOfflineButCannotMixWithDemo() throws Exception {
        var env=new MockEnvironment();
        assertThrows(IllegalStateException.class,()->new WechatChannel(env));
        keys("merchant");
        keys("platform");
        env.withProperty("xianguoji.wechat.appid","wxTest")
                .withProperty("payment.wechat.merchant","test")
                .withProperty("payment.wechat.notify","https://example.invalid/api/pub/payment/wechat")
                .withProperty("payment.wechat.serial","test")
                .withProperty("payment.wechat.private-key",directory.resolve("merchant.key").toString())
                .withProperty("payment.wechat.public-key",directory.resolve("platform.pub").toString())
                .withProperty("payment.wechat.public-key-id","PUB_KEY_ID_00000000000000000000000000000000")
                .withProperty("payment.wechat.api-v3-key",UUID.randomUUID().toString().replace("-",""));
        var channel=new WechatChannel(env);
        assertEquals("WECHAT",channel.name());
        assertThrows(IllegalStateException.class,()->new PaymentBook(null,List.of(channel),new DemoMode(true),false));
    }
}
