package com.xianguoji.server.module.payment;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.order.service.OrderService;
import com.xianguoji.server.module.order.entity.Order;
import com.xianguoji.server.module.order.mapper.OrderMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import static com.xianguoji.server.module.payment.PaymentChannel.*;
import static com.xianguoji.server.module.payment.PaymentBook.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentService {
    private final OrderService orders;
    private final OrderMapper mapper;
    private final PaymentBook book;
    private final JdbcTemplate db;

    private Order owner(Long uid,String no) {
        Order o=mapper.selectOne(new LambdaQueryWrapper<Order>().eq(Order::getOrderNo,no).eq(Order::getUserId,uid));
        if(o==null) throw new BizException(ResultCode.NOT_FOUND);
        return o;
    }

    private long expiry(Order order) {
        LocalDateTime end=order.getCreatedAt().plusMinutes(15);
        if(order.getGroupBuyInstanceId()!=null) {
            var group=db.queryForObject("SELECT expire_at FROM group_buy_instance WHERE id=?",LocalDateTime.class,order.getGroupBuyInstanceId());
            if(group!=null && group.isBefore(end)) end=group;
        }
        return end.atZone(ZoneId.of("Asia/Shanghai")).toEpochSecond();
    }

    public Map<String,Object> info(Long uid,String no,boolean refresh) {
        Order o=owner(uid,no);
        Entry e=book.find(no);
        if(refresh && o.getStatus()==0 && e!=null && "PENDING".equals(e.state())) {
            sync(e);
            e=book.find(no);
            o=owner(uid,no);
        }
        var methods=e==null ? book.choices(o) : List.of(e.channel());
        long now=Instant.now().getEpochSecond();
        return Map.of("methods",methods,"state",e==null?"NEW":e.state(),"status",o.getStatus(),
                "payStatus",o.getPayStatus(),"amount",o.getPayAmount(),"deliveryType",o.getDeliveryType(),
                "remaining",Math.min(900,Math.max(0,expiry(o)-now)),"group",Objects.requireNonNullElse(o.getGroupBuyInstanceId(),0L));
    }

    // The payment intent must commit before the first external call.
    public Map<String,Object> start(Long uid,String no,String method) {
        String openid=null;
        if ("WECHAT".equals(method)) {
            book.channel(method);
            openid=db.queryForObject("SELECT wx_openid FROM `user` WHERE id=?",String.class,uid);
            if(openid==null || openid.isBlank()) throw invalid("请先使用本小程序的微信账号登录");
        }
        Order order=orders.preparePayment(uid,no,method);
        Entry e=book.find(no);
        if(e==null || !e.channel().equals(method)) throw invalid("请核对原支付方式");
        Map<String,String> launch=Map.of();
        if("PENDING".equals(e.state()) && !"OFFLINE".equals(method)) {
            var req=new Request(e.ref(),e.cents(),"",0,openid,no,expiry(order));
            Result result;
            try {
                result=book.channel(method).start(req);
                verify(e,result);
            } catch(RuntimeException ex) {
                book.log(e,"START","UNKNOWN");
                throw invalid("支付结果待确认，请刷新查单后再试");
            }
            book.log(e,"START",result.state());
            if(result.paid()) orders.settlePayment(no,result,null);
            else if("FAILED".equals(result.state())) throw invalid("本次支付未成功，请重试");
            launch=result.launch();
        }
        Entry current=book.find(no);
        return Map.of("payNo",e.ref(),"payChannel",method,"orderNo",no,"state",current.state(),"launch",launch);
    }

    public void collect(String no,Long sid) {
        var e=book.find(no);
        if(e==null || !e.channel().equals("OFFLINE") || sid==null) throw invalid("没有线下待收款项");
        orders.settlePayment(no,new Result(e.ref(),e.cents(),"","PAID","O"+e.ref()),sid);
    }

    private void sync(Entry e) {
        var r=book.channel(e.channel()).query(new Request(e.ref(),e.cents()));
        verify(e,r);
        if(r.paid()) orders.settlePayment(e.no(),r,null);
        else db.update("UPDATE payment_order SET updated_at=CURRENT_TIMESTAMP WHERE pay_no=? AND state='PENDING'",e.ref());
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void notified(String channel,Result result) {
        if(!result.paid()) throw invalid("通知不是成功状态");
        book.channel(channel);
        String parent=result.parent().isEmpty()?result.ref():result.parent();
        var matches=db.queryForList("SELECT order_no FROM payment_order WHERE pay_no=? AND channel=?",String.class,parent,channel);
        if(matches.size()!=1) throw invalid("支付单与渠道不匹配");
        String no=matches.get(0);
        if(result.parent().isEmpty()) orders.settlePayment(no,result,null);
        else orders.finishRefund(result);
        db.update("INSERT INTO payment_notify(event_id,pay_no) VALUES(?,?) ON DUPLICATE KEY UPDATE pay_no=pay_no",
                channel+":"+result.ref(),parent);
    }

    public void refund(String ref) {
        var rows=db.query("SELECT order_no,cents,channel,retries FROM payment_refund WHERE refund_no=? AND state='PENDING'",
            (r,i)->new Pending(r.getString(1),r.getLong(2),r.getString(3),r.getInt(4)),ref);
        if(rows.isEmpty()) return;
        Pending job=rows.get(0);
        var e=book.find(job.no);
        if(e==null || !e.channel().equals(job.channel)) throw invalid("原交易渠道不一致");
        if(job.channel.equals("OFFLINE")) return;
        var req=new Request(ref,job.cents,e.ref(),e.cents(),null,null,0);
        try {
            Result result;
            if(job.channel.equals("ZERO") || (job.channel.equals("LEGACY_MOCK") && book.legacyEnabled()))
                result=new Result(ref,job.cents,e.ref(),"PAID","R"+ref);
            else {
                var channel=book.channel(job.channel);
                result=job.retries==0 ? channel.refund(req) : channel.query(req);
                if("MISSING".equals(result.state())) result=channel.refund(req);
            }
            if(result.paid()) {
                orders.finishRefund(result);
                return;
            }
        } catch(Exception failure) {
            log.warn("退款待复核，渠道={}，异常类型={}",job.channel,failure.getClass().getSimpleName());
        }
        int n=db.update("""
            UPDATE payment_refund SET retries=retries+1,next_at=?,updated_at=CURRENT_TIMESTAMP
            WHERE refund_no=? AND state='PENDING' AND retries=?
            """,LocalDateTime.now().plusSeconds(Math.min(600,5L<<Math.min(7,job.retries))),ref,job.retries);
        if(n==1 && job.retries==4) db.update("INSERT INTO payment_exception(reference_no,reason,expected_cents) VALUES(?,?,?)",
                ref,"退款多次待确认",job.cents);
    }
    private record Pending(String no,long cents,String channel,int retries) {}

    @Scheduled(fixedDelay=10000,initialDelay=20000)
    public void recover() {
        for(String no:db.queryForList("""
            SELECT order_no FROM payment_order WHERE state='PENDING' AND channel<>'OFFLINE'
            AND updated_at<? ORDER BY updated_at LIMIT 20
            """,String.class,LocalDateTime.now().minusSeconds(15))) {
            try { sync(book.find(no)); }
            catch(RuntimeException err) {
                db.update("UPDATE payment_order SET updated_at=CURRENT_TIMESTAMP WHERE order_no=? AND state='PENDING'",no);
                log.warn("查单未确认，异常类型={}",err.getClass().getSimpleName());
            }
        }
        for(String ref:db.queryForList("""
            SELECT refund_no FROM payment_refund WHERE state='PENDING' AND channel<>'OFFLINE'
            AND next_at<=CURRENT_TIMESTAMP ORDER BY next_at LIMIT 20
            """,String.class)) {
            try { refund(ref); }
            catch(RuntimeException err) { log.warn("退款任务异常类型={}",err.getClass().getSimpleName()); }
        }
    }
}
