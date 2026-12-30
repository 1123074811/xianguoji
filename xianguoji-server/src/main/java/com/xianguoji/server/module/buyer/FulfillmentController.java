package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.annotation.LoginRequired;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.security.LoginContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class FulfillmentController {
    private final JdbcTemplate db;
    private final BuyerOperations operations;

    @AdminRequired
    @GetMapping("/api/admin/order/requests")
    public R<?> requests() {
        return R.ok(db.queryForList("""
            SELECT o.order_no orderNo,l.remark note FROM `order` o JOIN order_status_log l
            ON l.id=(SELECT MAX(id) FROM order_status_log WHERE order_id=o.id
                     AND from_status=to_status AND to_status IN (3,4))
            WHERE o.status IN (3,4) AND l.operator_type=1 ORDER BY l.id LIMIT 100
            """));
    }

    @LoginRequired
    @Transactional
    @PostMapping("/api/u/order/{no}/fulfillment")
    public R<Void> request(@PathVariable String no, @RequestBody BuyerController.Text data) {
        return recordUpdate(no, data.text(), true);
    }

    @AdminRequired
    @Transactional
    @PostMapping("/api/admin/order/{no}/fulfillment")
    public R<Void> reply(@PathVariable String no, @RequestBody BuyerController.Text data) {
        return recordUpdate(no, data.text(), false);
    }

    private R<Void> recordUpdate(String no, String text, boolean buyer) {
        operations.fulfillment(no,text,buyer?LoginContext.uid():null, buyer?null:LoginContext.sid());
        return R.ok();
    }
}
