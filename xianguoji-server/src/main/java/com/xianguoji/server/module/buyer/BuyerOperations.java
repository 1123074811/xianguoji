package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.order.mapper.OrderStatusLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class BuyerOperations {
    private final JdbcTemplate db;
    private final LoyaltyController loyalty;
    private final OrderStatusLogMapper logs;

    private static BizException invalid(String msg) {
        return new BizException(ResultCode.BIZ_ERROR,msg);
    }
    // 金额使用数据库 DECIMAL。完成后才入账，审核中暂不计入可用额度。
    static final String EARNED = """
        SELECT o.order_no orderNo, FLOOR(GREATEST(0,o.pay_amount-o.delivery_fee-
          COALESCE((SELECT SUM(r.amount) FROM refund r WHERE r.order_id=o.id AND r.status=3),0))) earned,
          o.finished_at finishedAt FROM `order` o
        WHERE o.user_id=? AND o.status=5 AND o.pay_status=1
        """;
    long growth(long id) {
        return db.queryForObject("SELECT COALESCE(SUM(earned),0) FROM ("+EARNED+") t",Long.class,id);
    }
    long spent(long id) {
        return db.queryForObject("SELECT COALESCE(SUM(cost),0) FROM member_redemption WHERE user_id=?",Long.class,id);
    }


    public String benefits(long uid) {
        long growth=growth(uid), points=growth-spent(uid);
        String level=loyalty.levels().stream().filter(l->growth>=l.threshold())
                .reduce((a,b)->b).map(LoyaltyController.Level::name).orElse("会员");
        var options=loyalty.gifts(false).stream().filter(g->g.stock()==null || g.stock()>0)
                .filter(g->growth>=g.threshold() && points>=g.cost()).limit(4)
                .map(g->g.name()+"（"+g.cost()+" 积分）").toList();
        return level+" · 成长值 "+growth+"，可用积分 "+points+"。"
                +(options.isEmpty()?"目前暂无可兑换的奖励。":"可兑换："+String.join("、",options)+"。");
    }

    @Transactional
    public void invoice(long uid,String no,String input) {
        String title=Objects.toString(input,"").strip();
        if(title.isBlank()||title.length()>80)throw invalid("请填写发票抬头");
        var orders=db.queryForList("SELECT id FROM `order` WHERE user_id=? AND order_no=? AND status=5 AND pay_status=1 AND pay_amount>0 FOR UPDATE",uid,no);
        if(orders.isEmpty()) throw invalid("订单暂不可申请开票");
        Object id=orders.get(0).get("id");
        if(db.update("INSERT IGNORE INTO invoice_request(order_id,title) VALUES(?,?)",id,title)==0) {
            if(db.update("UPDATE invoice_progress SET state='pending',note=NULL,document=NULL WHERE order_id=? AND state IN ('more','rejected')",id)==0)
                throw invalid("开票申请已提交");
            db.update("UPDATE invoice_request SET title=?,handled_at=NULL,reply=NULL WHERE order_id=?",title,id);
        } else db.update("INSERT INTO invoice_progress(order_id,state) VALUES(?,'pending')",id);
    }

    @Transactional
    public void fulfillment(String no,String text,Long uid,Long sid) {
        if ((uid==null)==(sid==null)) throw new BizException(ResultCode.ACCESS_DENIED);
        boolean buyer=uid!=null;
        if (text == null || text.isBlank() || text.length() > 180)
            throw new BizException(ResultCode.PARAM_ERROR, "请填写 1 至 180 字的说明");
        var rows = db.queryForList("SELECT id,user_id,status FROM `order` WHERE order_no=? FOR UPDATE", no);
        if (rows.isEmpty() || (buyer && !rows.get(0).get("user_id").toString().equals(String.valueOf(uid))))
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
            if (note.equals(last.get(0).get("remark"))) return;
            if (buyer && ((Number) last.get(0).get("operator_type")).intValue() == 1)
                throw new BizException(ResultCode.CONFLICT, "已提交，请等待商家处理");
        }
        db.update("""
            INSERT INTO order_status_log(order_id,from_status,to_status,operator_type,operator_id,remark)
            VALUES(?,?,?,?,?,?)
            """, id, status, status, buyer ? 1 : 2, buyer ? uid : sid, note);
        if (!buyer) logs.notifyBuyer(id, title, note);
    }
}
