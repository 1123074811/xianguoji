package com.xianguoji.server.module.payment;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.annotation.LoginRequired;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.security.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService service;
    private final MockChannel mock;

    @LoginRequired
    @GetMapping("/api/u/payment/{no}")
    public R<?> info(@PathVariable String no) {
        return R.ok(service.info(LoginContext.uid(),no,false));
    }

    @LoginRequired
    @PostMapping("/api/u/payment/{no}/query")
    public R<?> query(@PathVariable String no) {
        return R.ok(service.info(LoginContext.uid(),no,true));
    }

    public record Choice(String payMethod) {}

    @LoginRequired
    @PostMapping("/api/u/order/{no}/pay")
    public R<?> pay(@PathVariable String no,@RequestBody Choice choice) {
        if(choice.payMethod()==null) throw PaymentBook.invalid("请选择支付方式");
        return R.ok(service.start(LoginContext.uid(),no,choice.payMethod().toUpperCase(Locale.ROOT)));
    }

    @PostMapping("/api/pub/payment/mock")
    public R<Void> mock(@RequestHeader("X-Time") String time,@RequestHeader("X-Signature") String signature,
                        @RequestBody byte[] body) {
        service.notified("MOCK",mock.verify(time,signature,body));
        return R.ok();
    }

    @AdminRequired(roles={"owner","admin","finance"})
    @PostMapping("/api/admin/payment/{no}/collect")
    public R<Void> collect(@PathVariable String no) {
        service.collect(no,LoginContext.sid());
        return R.ok();
    }
}
