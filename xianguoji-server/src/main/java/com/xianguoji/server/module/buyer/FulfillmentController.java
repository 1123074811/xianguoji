package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.annotation.LoginRequired;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.security.LoginContext;
import com.xianguoji.server.module.order.mapper.OrderStatusLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class FulfillmentController {
    private final JdbcTemplate db;
    private final OrderStatusLogMapper logs;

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
        if (text == null || text.isBlank() || text.length() > 180)
            throw new BizException(ResultCode.PARAM_ERROR, "请填写 1 至 180 字的说明");
        var rows = db.queryForList("SELECT id,user_id,status FROM `order` WHERE order_no=? FOR UPDATE", no);
        if (rows.isEmpty() || (buyer && !rows.get(0).get("user_id").toString().equals(String.valueOf(LoginContext.uid()))))
            throw new BizException(ResultCode.NOT_FOUND);
        long id = ((Number) rows.get(0).get("id")).longValue();
        int status = ((Number) rows.get(0).get("status")).intValue();
        if (status != 3 && status != 4) throw new BizException(ResultCode.ORDER_STATUS_INVALID);
        var last = db.queryForList("""
            SELECT operator_type,remark FROM order_status_log WHERE order_id=?
            AND from_status=to_status AND to_status IN (3,4) ORDER BY id DESC LIMIT 1
            """, id);
        String title = status == 4 ? (buyer ? "申请自提改约" : "自提安排更新")
                                   : (buyer ? "反馈配送异常" : "配送安排更新");
        String note = title + " · " + text.strip();
        if (!last.isEmpty()) {
            if (note.equals(last.get(0).get("remark"))) return R.ok();
            if (buyer && ((Number) last.get(0).get("operator_type")).intValue() == 1)
                throw new BizException(ResultCode.CONFLICT, "已提交，请等待商家处理");
        }
        db.update("""
            INSERT INTO order_status_log(order_id,from_status,to_status,operator_type,operator_id,remark)
            VALUES(?,?,?,?,?,?)
            """, id, status, status, buyer ? 1 : 2, buyer ? LoginContext.uid() : LoginContext.sid(), note);
        if (!buyer) logs.notifyBuyer(id, title, note);
        return R.ok();
    }
}
