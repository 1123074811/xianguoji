package com.xianguoji.server.module.payment;

import com.xianguoji.server.common.config.DemoMode;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.order.entity.Order;
import com.xianguoji.server.module.order.entity.Refund;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import static com.xianguoji.server.module.payment.PaymentChannel.*;

/** Call mutations inside the transaction holding the business order's row lock. */
@Service
public class PaymentBook {
    public record Entry(String no, String ref, long cents, String channel, String state, String trade) {}
    private final JdbcTemplate db;
    private final Map<String,PaymentChannel> channels=new LinkedHashMap<>();
    private final boolean offline;
    private final boolean demoEnabled;

    public PaymentBook(JdbcTemplate db,List<PaymentChannel> providers,DemoMode demo,
                       @Value("${payment.offline:false}") boolean offline) {
        this.db=db;
        this.offline=offline;
        this.demoEnabled=demo.enabled();
        for(var p:providers) {
            if(p instanceof MockChannel mock && !mock.available()) continue;
            if((p.name().equals("MOCK") || p.name().equals("SANDBOX")) && !demo.enabled())
                throw new IllegalStateException("Test payments require explicit demo mode");
            if(demo.enabled() && Set.of("WECHAT","ALIPAY").contains(p.name()))
                throw new IllegalStateException("Live and demo payments cannot coexist");
            channels.put(p.name(),p);
        }
    }

    public static BizException invalid(String message) { return new BizException(ResultCode.CONFLICT,message); }
    public static long cents(BigDecimal value) { return value.movePointRight(2).longValueExact(); }
    private static String ref() { return UUID.randomUUID().toString().replace("-",""); }
    public PaymentChannel channel(String name) {
        var channel=channels.get(name);
        if (channel==null) throw invalid("该支付渠道未开放");
        return channel;
    }
    public List<String> choices(Order order) {
        if (order.getPayAmount().signum()==0) return List.of("ZERO");
        List<String> result=new ArrayList<>(channels.keySet());
        if (offline && order.getGroupBuyInstanceId()==null) result.add("OFFLINE");
        return result;
    }
    public Entry find(String orderNo) {
        return db.query("SELECT order_no,pay_no,cents,channel,state,trade_no FROM payment_order WHERE order_no=?",
            (r,i)->new Entry(r.getString(1),r.getString(2),r.getLong(3),r.getString(4),r.getString(5),r.getString(6)),
            orderNo).stream().findFirst().orElse(null);
    }
    public void log(Entry e,String action,String result) {
        db.update("INSERT INTO payment_attempt(pay_no,action,result) VALUES(?,?,?)",e.ref,action,result);
    }
    public Entry begin(Order order,String method) {
        String no=order.getOrderNo();
        if (!choices(order).contains(method)) throw invalid("当前订单不支持该方式");
        Entry old=find(no);
        if(old!=null) {
            if(!old.channel.equals(method) || old.cents!=cents(order.getPayAmount()) || old.state.equals("CLOSED"))
                throw invalid("已有其他支付请求，请先核实交易结果");
            return old;
        }
        Entry e=new Entry(no,ref(),cents(order.getPayAmount()),method,"PENDING",null);
        db.update("INSERT INTO payment_order(order_no,pay_no,channel,cents,state) VALUES(?,?,?,?,'PENDING')",
                no,e.ref,method,e.cents);
        log(e,"CREATE","PENDING");
        return e;
    }
    public static void verify(Entry e,Result result) {
        if (e==null || !e.ref.equals(result.ref()) || e.cents!=result.cents() || !"".equals(result.parent())
                || (result.paid() && (result.trade()==null || result.trade().isBlank())))
            throw invalid("支付单号或金额不匹配");
    }
    public void record(Entry e,Result result,Long staffId) {
        verify(e,result);
        if(!result.paid() || db.update("""
              UPDATE payment_order SET state='PAID',trade_no=?,staff_id=?,updated_at=CURRENT_TIMESTAMP
              WHERE pay_no=? AND state='PENDING'
              """,result.trade(),staffId,e.ref)!=1) throw invalid("支付状态已变化");
        log(e,"CONFIRM","PAID");
    }

    // Close is idempotent. Never free stock on an unknown or paid transaction.
    public void close(Order order) {
        Entry e=find(order.getOrderNo());
        if(e==null || e.state.equals("CLOSED")) return;
        if(!e.state.equals("PENDING")) throw invalid("该订单已收款");
        if(!Set.of("ZERO","OFFLINE").contains(e.channel)) {
            var req=new Request(e.ref,e.cents,"",0,null,e.no,
                    order.getCreatedAt().plusMinutes(15).atZone(java.time.ZoneId.of("Asia/Shanghai")).toEpochSecond());
            var result=channel(e.channel).close(req);
            verify(e,result);
            if(!result.closed()) throw invalid("渠道尚未确认关单，请先查询支付状态");
        }
        db.update("UPDATE payment_order SET state='CLOSED',updated_at=CURRENT_TIMESTAMP WHERE pay_no=?",e.ref);
        log(e,"CLOSE","CLOSED");
    }

    // Only the previous demo implementation generated this exact trade ID format.
    // Never synthesize gateway receipts or import orders marked as real channels.
    private boolean legacy(Order order) {
        return demoEnabled && "MOCK".equals(order.getPayMethod()) && Integer.valueOf(1).equals(order.getPayStatus())
                && order.getPayTradeNo()!=null && order.getPayTradeNo().matches("MOCK[0-9]{18}");
    }

    public boolean legacyEnabled() { return demoEnabled; }

    public void enqueue(Order order,Refund refund,Long staffId) {
        Entry e=find(order.getOrderNo());
        if (e==null && legacy(order)) {
            db.update("""
                INSERT INTO payment_order(order_no,pay_no,channel,cents,state,trade_no)
                VALUES(?,?,'LEGACY_MOCK',?,'PAID',?)
                """,order.getOrderNo(),order.getPayTradeNo(),cents(order.getPayAmount()),order.getPayTradeNo());
            e=find(order.getOrderNo());
            log(e,"IMPORT","PAID");
            db.update("""
                INSERT INTO payment_refund(refund_no,order_no,channel,cents,state,trade_no)
                SELECT refund_no,?,'LEGACY_MOCK',ROUND(amount*100),'PAID',refund_transaction_id
                FROM refund WHERE order_id=? AND status=3
                """,order.getOrderNo(),order.getId());
        }
        if (e==null || !"PAID".equals(e.state)
                || ("LEGACY_MOCK".equals(e.channel) ? !legacy(order) : !e.channel.equals(order.getPayMethod()))
                || !Objects.equals(order.getPayTradeNo(),e.trade) || e.cents!=cents(order.getPayAmount()))
            throw invalid("缺少匹配的已支付流水，请核对原渠道");
        if(!Set.of("ZERO","OFFLINE","LEGACY_MOCK").contains(e.channel)) channel(e.channel);
        long amount=cents(refund.getAmount());
        long used=db.queryForObject("SELECT COALESCE(SUM(cents),0) FROM payment_refund WHERE order_no=?",Long.class,e.no);
        if(amount<0 || used+amount>e.cents) throw new BizException(ResultCode.REFUND_AMOUNT_INVALID);
        db.update("""
           INSERT INTO payment_refund(refund_no,order_no,channel,cents,state,staff_id)
           VALUES(?,?,?,?,'PENDING',?)
           """,refund.getRefundNo(),e.no,e.channel,amount,staffId);
        refund.setStatus(1);
        refund.setRefundChannel(e.channel);
        refund.setHandledBy(staffId);
        log(e,"REFUND","PENDING");
    }
    public void finish(Order order,Refund refund,Result result) {
        Entry e=find(order.getOrderNo());
        if (e==null || !result.paid() || !result.ref().equals(refund.getRefundNo()) || !e.ref.equals(result.parent())
                || result.trade()==null || result.trade().isBlank() || cents(refund.getAmount())!=result.cents()
                || db.update("""
                    UPDATE payment_refund SET state='PAID',trade_no=?,updated_at=CURRENT_TIMESTAMP
                    WHERE refund_no=? AND order_no=? AND cents=? AND channel=? AND state='PENDING'
                    """,result.trade(),result.ref(),e.no,result.cents(),e.channel)!=1)
            throw invalid("退款渠道结果不一致");
        refund.setStatus(3);
        refund.setRefundTransactionId(result.trade());
        refund.setHandledAt(LocalDateTime.now());
        log(e,"REFUND","PAID");
    }
}
