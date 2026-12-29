package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/admin/invoice")
@AdminRequired(roles={"owner","admin","finance"})
@RequiredArgsConstructor
public class InvoiceController {
    private final JdbcTemplate db;
    @GetMapping
    public R<?> pending(){
        return R.ok(db.queryForList("""
            SELECT i.title, COALESCE(p.state,'pending') state,o.order_no orderNo,o.pay_amount-COALESCE(
            (SELECT SUM(r.amount) FROM refund r WHERE r.order_id=o.id AND r.status=3),0) amount
            FROM invoice_request i JOIN `order` o ON o.id=i.order_id LEFT JOIN invoice_progress p ON p.order_id=i.order_id
            WHERE i.handled_at IS NULL AND o.status=5 ORDER BY i.created_at LIMIT 100
            """));
    }
    public record Decision(String text,String state,String document){}
    @Transactional
    @PostMapping("/{no}")
    public R<?> handle(@PathVariable String no,@RequestBody Decision data){
        if(data.text()==null||data.text().isBlank()||data.text().length()>180)
            throw new BizException(ResultCode.PARAM_ERROR,"请填写开票处理结果");
        String state=data.state()==null?"handled":data.state();
        if(!java.util.Set.of("more","processing","issued","handled","rejected").contains(state))
            throw new BizException(ResultCode.PARAM_ERROR);
        if(state.equals("issued") && (data.document()==null||!data.document().matches("https://[^ ]{1,480}")))
            throw new BizException(ResultCode.PARAM_ERROR,"请填写开票平台的 HTTPS 下载地址");
        if(db.update("""
            UPDATE invoice_request i JOIN `order` o ON o.id=i.order_id
            SET i.handled_at=IF(?='processing',NULL,NOW()), i.reply=? WHERE o.order_no=? AND o.status=5 AND i.handled_at IS NULL
            """,state,data.text(),no)!=1)throw new BizException(ResultCode.CONFLICT);
        db.update("""
            INSERT INTO invoice_progress(order_id,state,note,document)
            SELECT id,?,?,? FROM `order` WHERE order_no=?
            ON DUPLICATE KEY UPDATE state=VALUES(state),note=VALUES(note),document=VALUES(document)
            """,state,data.text(),state.equals("issued")?data.document():null,no);
        db.update("""
            INSERT INTO message(user_id,type,title,content,link_url)
            SELECT user_id,2,'发票申请有更新',?,'/pagesC/buyer/index?tab=bills' FROM `order` WHERE order_no=?
            """,data.text(),no);
        return R.ok();
    }
}
