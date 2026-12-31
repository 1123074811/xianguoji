package com.xianguoji.server.module.payment;

import com.xianguoji.server.module.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import static com.xianguoji.server.module.payment.PaymentBook.invalid;

@Service
@RequiredArgsConstructor
public class FinanceService {
    private final JdbcTemplate db;
    private final MockChannel mock;
    private final TransactionTemplate transaction;
    private final OrderService orders;
    private final PaymentBook book;

    private static final String LEDGER = """
        (SELECT order_no,pay_no AS ref,channel,state,cents,trade_no,updated_at,staff_id,'PAY' AS kind FROM payment_order
         UNION ALL
         SELECT order_no,refund_no,channel,state,cents,trade_no,updated_at,staff_id,'REFUND' FROM payment_refund) l
        """;

    public Map<String,Object> list(int page,String filter) {
        if(page<1 || page>100000 || !Set.of("ALL","PENDING","REFUND","OFFLINE","PAID","CLOSED").contains(filter))
            throw invalid("无效的流水筛选条件");
        String from=" FROM "+LEDGER+switch(filter) {
            case "ALL" -> "";
            case "REFUND" -> " WHERE kind='REFUND'";
            case "OFFLINE" -> " WHERE channel='OFFLINE'";
            default -> " WHERE state='"+filter+"'";
        };
        return Map.of("mock",mock.available(),
            "rows",db.queryForList("SELECT *"+from+" ORDER BY updated_at DESC,ref DESC LIMIT 20 OFFSET ?",(page-1)*20),
            "total",db.queryForObject("SELECT COUNT(*)"+from,Long.class),
            "totals",db.queryForList("""
                SELECT channel,
                    SUM(IF(kind='PAY' AND state='PAID',cents,0)) collected,
                    SUM(IF(kind='REFUND' AND state='PAID',cents,0)) refunded,
                    SUM(IF(kind='PAY' AND state='PENDING',cents,0)) outstanding,
                    SUM(IF(kind='REFUND' AND state='PENDING',cents,0)) pending_refund
                FROM """+" "+LEDGER+" GROUP BY channel ORDER BY channel"),
            "exceptions",db.queryForList("SELECT * FROM payment_exception WHERE resolved_at IS NULL ORDER BY id LIMIT 50"),
            "bill",db.queryForList("SELECT * FROM payment_bill ORDER BY id DESC LIMIT 1"));
    }

    @Transactional
    public void confirmRefund(String ref, Long staff) {
        var rows=db.queryForList("SELECT order_no,cents FROM payment_refund WHERE refund_no=? AND channel='OFFLINE' AND state='PENDING'",ref);
        if(rows.isEmpty() || staff==null) throw invalid("没有待确认的线下退款");
        var row=rows.get(0);
        // Serialize acknowledgements with the same order-first lock order used by the refund worker.
        db.queryForObject("SELECT id FROM `order` WHERE order_no=? FOR UPDATE",Long.class,row.get("order_no"));
        if(!"PENDING".equals(db.queryForObject("SELECT state FROM payment_refund WHERE refund_no=? FOR UPDATE",String.class,ref)))
            throw invalid("此笔线下退款已处理");
        var payment=book.find((String)row.get("order_no"));
        if(payment==null || !"OFFLINE".equals(payment.channel())) throw invalid("原收款流水不匹配");
        orders.finishRefund(new PaymentChannel.Result(ref,((Number)row.get("cents")).longValue(),payment.ref(),"PAID","R"+ref));
        if(db.update("UPDATE payment_refund SET staff_id=? WHERE refund_no=? AND state='PAID' AND channel='OFFLINE'",staff,ref)!=1)
            throw invalid("线下退款状态已变化");
    }

    public void resolve(long id,String note,Long staff) {
        if(note==null || note.isBlank() || note.length()>160 || db.update("""
            UPDATE payment_exception SET resolved_at=CURRENT_TIMESTAMP,staff_id=?,note=?
            WHERE id=? AND resolved_at IS NULL
            """,staff,note.trim(),id)!=1) throw invalid("请填写处理说明并确认差异仍未处理");
    }

    private record Difference(String ref,String reason,Long local,Long remote) {}

    @Scheduled(cron="0 15 3 * * *",zone="Asia/Shanghai")
    public void daily() {
        if(mock.available()) reconcile(null);
    }

    public void reconcile(Long staff) {
        if(!mock.available()) throw invalid("演示账单未启用");
        // Snapshot local rows before requesting the bill. Recheck new receipts on the next run.
        var local=db.query("""
            SELECT ref,cents,trade_no,kind,pay_no, l.state FROM (
              SELECT pay_no ref,cents,trade_no,'PAY' kind,pay_no,state FROM payment_order WHERE channel='MOCK'
              UNION ALL
              SELECT r.refund_no,r.cents,r.trade_no,'REFUND',p.pay_no,r.state
              FROM payment_refund r JOIN payment_order p ON p.order_no=r.order_no WHERE r.channel='MOCK'
            ) l
            """,(r,i)->new PaymentChannel.Result(r.getString(1),r.getLong(2),
                "PAY".equals(r.getString(4))?"":r.getString(5),r.getString(6),r.getString(3)));
        Map<String,PaymentChannel.Result> remote=new HashMap<>();
        mock.bill().forEach(r->remote.put(r.ref(),r));
        var differences=new ArrayList<Difference>();
        int count=0;
        for(var item:local) {
            var actual=remote.remove(item.ref());
            if(!item.paid() && actual==null) continue;
            if(!item.paid() && db.queryForObject("SELECT COUNT(*) FROM "+LEDGER+
                    " WHERE ref=? AND channel='MOCK' AND state='PAID'",Integer.class,item.ref())>0) continue;
            count++;
            if(actual==null) differences.add(new Difference(item.ref(),"渠道缺少流水",item.cents(),null));
            else if(!item.equals(actual)) differences.add(new Difference(item.ref(),"状态、金额或交易号不符",item.cents(),actual.cents()));
        }
        for(var item:remote.values()) {
            if(db.queryForObject("SELECT COUNT(*) FROM "+LEDGER+" WHERE ref=? AND channel='MOCK'",Integer.class,item.ref())>0) continue;
            count++;
            differences.add(new Difference(item.ref(),"本地缺少流水",null,item.cents()));
        }
        int checked=count;
        transaction.executeWithoutResult(status->{
            db.update("INSERT INTO payment_bill(checked_count,differences,staff_id) VALUES(?,?,?)",checked,differences.size(),staff);
            Long id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
            for(var d:differences) db.update("""
                INSERT INTO payment_exception(bill_id,reference_no,reason,expected_cents,actual_cents)
                SELECT ?,?,?,?,? WHERE NOT EXISTS
                  (SELECT 1 FROM payment_exception WHERE reference_no=? AND reason=? AND resolved_at IS NULL)
                """,id,d.ref,d.reason,d.local,d.remote,d.ref,d.reason);
        });
    }
}
