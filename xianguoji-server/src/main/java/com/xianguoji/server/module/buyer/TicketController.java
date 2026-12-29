package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import com.xianguoji.server.common.security.LoginContext;

@RestController
@AdminRequired
@RequestMapping("/api/admin/tickets")
@RequiredArgsConstructor
public class TicketController {
    private final JdbcTemplate db;

    @GetMapping
    public R<?> pending() {
        return R.ok(db.queryForList("""
            SELECT id,content,images FROM feedback WHERE status=0 ORDER BY id LIMIT 100
            """));
    }

    @Transactional
    @PostMapping("/{id}")
    public R<Void> handle(@PathVariable long id, @RequestBody BuyerController.Text data) {
        if (data.text() == null || data.text().isBlank() || data.text().length() > 180)
            throw new BizException(ResultCode.PARAM_ERROR, "请填写 1 至 180 字的处理结果");
        if (db.update("UPDATE feedback SET status=1 WHERE id=? AND status=0", id) != 1)
            throw new BizException(ResultCode.CONFLICT, "该工单已处理或不存在");
        db.update("INSERT INTO buyer_ticket_reply(feedback_id,staff_id,reply) VALUES(?,?,?)",
                id, LoginContext.sid(), data.text().strip());
        db.update("""
            INSERT INTO message(user_id,type,title,content,link_url)
            SELECT user_id,1,'服务工单已回复',?,'/pagesC/buyer/index?tab=tickets' FROM feedback WHERE id=?
            """, data.text(), id);
        return R.ok();
    }
}
