package com.xianguoji.server.module.payment;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.security.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@AdminRequired(roles={"owner","admin","finance"})
@RequestMapping("/api/admin/payment")
public class FinanceController {
    private final FinanceService finance;

    @GetMapping("/ledger")
    public R<?> ledger(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="ALL") String filter) {
        return R.ok(finance.list(page,filter));
    }
    @PostMapping("/reconcile")
    public R<Void> reconcile() {
        finance.reconcile(LoginContext.sid());
        return R.ok();
    }
    @PostMapping("/refund/{ref}/confirm")
    public R<Void> confirm(@PathVariable String ref) {
        finance.confirmRefund(ref,LoginContext.sid());
        return R.ok();
    }
    public record Resolution(String note) {}
    @PostMapping("/exceptions/{id}/resolve")
    public R<Void> resolve(@PathVariable long id,@RequestBody Resolution resolution) {
        finance.resolve(id,resolution.note(),LoginContext.sid());
        return R.ok();
    }
}
