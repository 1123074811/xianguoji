package com.xianguoji.server.module.buyer;

import com.xianguoji.server.common.annotation.LoginRequired;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.security.LoginContext;
import com.xianguoji.server.module.promo.entity.Coupon;
import com.xianguoji.server.module.promo.mapper.CouponMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequestMapping("/api/u/buyer")
@LoginRequired
@RequiredArgsConstructor
public class BuyerController {
    private final JdbcTemplate db;
    private final CouponMapper coupons;
    private final org.springframework.data.redis.core.StringRedisTemplate redis;
    private final com.xianguoji.server.common.config.DemoMode demo;

    @GetMapping("/devices")
    public R<?> devices(@RequestAttribute("buyerDevice") String device) {
        return R.ok(db.queryForList("""
            SELECT label,created_at loggedAt,device=? isCurrent FROM buyer_session
            WHERE user_id=? AND expires_at>NOW() ORDER BY created_at DESC
            """,device,uid()));
    }

    @PostMapping("/signout-others")
    public R<?> others(@RequestAttribute("buyerDevice") String device) {
        return R.ok(db.update("DELETE FROM buyer_session WHERE user_id=? AND device<>?",uid(),device));
    }

    record Bind(String phone,String code) {}
    @PostMapping("/phone")
    @Transactional
    public R<?> bind(@RequestBody Bind data,@RequestAttribute("buyerDevice") String device) {
        demo.requireEnabled();
        if(data.phone==null || !data.phone.matches("1[3-9][0-9]{9}") ||
                data.code==null || !data.code.equals(redis.opsForValue().getAndDelete("sms:code:"+data.phone)))
            throw invalid("手机或验证码无效，请重新获取");
        if(db.queryForObject("SELECT COUNT(*) FROM `user` WHERE phone=?",Integer.class,data.phone)>0)
            throw invalid("该手机号已绑定");
        db.update("UPDATE `user` SET phone=? WHERE id=?",data.phone,uid());
        return others(device);
    }

    @PostMapping("/close")
    @Transactional
    public R<?> close(@RequestBody Text data) {
        long id=uid();
        if(!"确认注销".equals(data.text)) throw invalid("请确认注销");
        db.queryForObject("SELECT id FROM `user` WHERE id=? FOR UPDATE",Long.class,id);
        if(db.queryForObject("SELECT COUNT(*) FROM `order` WHERE user_id=? AND status IN (0,1,2,3,4,7)",Integer.class,id)>0)
            throw invalid("请先处理未完成的交易和售后");
        if(db.queryForObject("SELECT COUNT(*) FROM invoice_request i JOIN `order` o ON i.order_id=o.id WHERE o.user_id=? AND o.status=5 AND i.handled_at IS NULL",Integer.class,id)>0)
            throw invalid("请先完成开票申请");
        for(String table: List.of("buyer_session","user_address","sku_subscription","buyer_preference","footprint","favorite","cart_item","search_history"))
            db.update("DELETE FROM "+table+" WHERE user_id=?",id);
        db.update("UPDATE `user` SET phone=NULL,wx_openid=NULL,wx_unionid=NULL,nickname='已注销',avatar=NULL,birthday=NULL,status=0 WHERE id=?",id);
        return R.ok();
    }

    @PostMapping("/withdraw")
    @Transactional
    public R<?> withdraw() {
        prefs(new Preferences(false,false));
        db.update("DELETE FROM footprint WHERE user_id=?",uid());
        db.update("DELETE FROM sku_subscription WHERE user_id=?",uid());
        db.update("DELETE FROM buyer_session WHERE user_id=?",uid());
        return R.ok();
    }

    @GetMapping("/tickets")
    public R<?> tickets(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="") String q) {
        return R.ok(db.queryForList("""
            SELECT f.id,f.content,f.status,b.rating,t.reply FROM feedback f
            LEFT JOIN buyer_rating b ON b.feedback_id=f.id
            LEFT JOIN buyer_ticket_reply t ON t.feedback_id=f.id
            WHERE f.user_id=? AND (f.content LIKE ? OR CAST(f.id AS CHAR)=?) ORDER BY f.id DESC LIMIT 50 OFFSET ?
            """,uid(),"%"+q+"%",q,offset(page,50)));
    }
    @PostMapping("/tickets/{id}/{rating}")
    public R<?> rate(@PathVariable long id,@PathVariable int rating) {
        if(rating<1 || rating>5 || db.update("""
            INSERT IGNORE INTO buyer_rating(feedback_id,rating)
            SELECT id,? FROM feedback WHERE user_id=? AND id=? AND status=1
            """,rating,uid(),id)!=1)throw invalid("该工单不可评价");
        return R.ok();
    }


    private long uid() {
        Long id = LoginContext.uid();
        if (id == null) throw new BizException(ResultCode.ACCESS_DENIED);
        return id;
    }
    private static BizException invalid(String message) {
        return new BizException(ResultCode.BIZ_ERROR, message);
    }

    private int offset(int page,int size) {
        if(page<1||page>1000000) throw invalid("页码无效");
        return (page-1)*size;
    }
    private final LoyaltyController loyalty;
    // 金额使用数据库 DECIMAL。完成后才入账，审核中暂不计入可用额度。
    private static final String EARNED = """
        SELECT o.order_no orderNo, FLOOR(GREATEST(0,o.pay_amount-o.delivery_fee-
          COALESCE((SELECT SUM(r.amount) FROM refund r WHERE r.order_id=o.id AND r.status=3),0))) earned,
          o.finished_at finishedAt FROM `order` o
        WHERE o.user_id=? AND o.status=5 AND o.pay_status=1
        """;
    private long growth(long id) {
        return db.queryForObject("SELECT COALESCE(SUM(earned),0) FROM ("+EARNED+") t",Long.class,id);
    }
    private long spent(long id) {
        return db.queryForObject("SELECT COALESCE(SUM(cost),0) FROM member_redemption WHERE user_id=?",Long.class,id);
    }

    @GetMapping("/member")
    @Transactional(readOnly=true)
    public R<?> member(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="") String q) {
        long id=uid(), value=growth(id);
        String key="%"+q+"%";
        return R.ok(Map.of("growth",value,"points",value-spent(id),"gifts",loyalty.gifts(false),"levels",loyalty.levels(),
                "earned",db.queryForList(EARNED+" AND o.order_no LIKE ? ORDER BY o.id DESC LIMIT 30 OFFSET ?",id,key,offset(page,30)),
                "spent",db.queryForList("""
                    SELECT c.name, r.cost, r.created_at createdAt FROM member_redemption r
                    JOIN coupon c ON c.id=r.coupon_id WHERE r.user_id=? AND c.name LIKE ? ORDER BY r.id DESC LIMIT 30 OFFSET ?
                    """,id,key,offset(page,30))));
    }

    record Redeem(int index,String requestKey,Integer giftId,Integer revision) {}
    @PostMapping("/redeem")
    @Transactional
    public R<?> redeem(@RequestBody Redeem req) {
        long id=uid();
        if(req.index<0 || req.requestKey==null ||
                !req.requestKey.matches("[a-zA-Z0-9_-]{8,72}")) throw invalid("兑换参数不正确");
        db.queryForObject("SELECT id FROM `user` WHERE id=? AND status=1 FOR UPDATE",Long.class,id);
        if(db.queryForObject("SELECT COUNT(*) FROM member_redemption WHERE user_id=? AND request_key=?",
                Integer.class,id,req.requestKey)>0) return R.ok();
        var g=loyalty.take(req.index,req.giftId,req.revision);
        long value=growth(id);
        if(value<g.threshold() || value-spent(id)<g.cost()) throw invalid("成长值或积分不足");
        // 每次创建一张已全部领完的券模板，普通领券接口也会拒绝重复发放。
        Coupon c=new Coupon();
        c.setName("积分兑换 · "+g.name());
        c.setType(1); c.setScope(1); c.setStatus(1); c.setMinAmount(BigDecimal.valueOf(g.minimum()));
        c.setAmount(BigDecimal.valueOf(g.amount())); c.setTotal(1); c.setReceivedCount(1);
        c.setValidType(2); c.setValidDays(30); c.setPerUserLimit(1);
        coupons.insert(c);
        db.update("INSERT INTO member_redemption(user_id,request_key,coupon_id,cost) VALUES(?,?,?,?)",
                id,req.requestKey,c.getId(),g.cost());
        db.update("INSERT INTO user_coupon(user_id,coupon_id,expire_at) VALUES(?,?,DATE_ADD(NOW(),INTERVAL 30 DAY))",id,c.getId());
        return R.ok();
    }

    @GetMapping("/alerts")
    public R<?> alerts() {
        return R.ok(db.queryForList("""
            SELECT w.sku_id skuId, w.kind, w.price, s.spec_name specName, s.product_id productId, p.name
            FROM sku_subscription w LEFT JOIN product_sku s ON s.id=w.sku_id LEFT JOIN product p ON p.id=s.product_id
            WHERE w.user_id=? ORDER BY w.created_at DESC
            """,uid()));
    }

    record Subscription(long skuId,boolean enable) {}
    @PostMapping("/alerts")
    @Transactional
    public R<?> subscribe(@RequestBody Subscription data) {
        long id=uid();
        db.update("DELETE FROM sku_subscription WHERE user_id=? AND sku_id=?",id,data.skuId);
        if(data.enable && db.update("""
            INSERT INTO sku_subscription(user_id,sku_id,kind,price)
            SELECT ?,s.id,IF(s.stock>0,'price','stock'),s.price FROM product_sku s
            JOIN product p ON p.id=s.product_id WHERE s.id=? AND s.status=1 AND p.status=1
            """,id,data.skuId)!=1) throw invalid("该规格已下架");
        return R.ok();
    }

    record Preferences(boolean alerts,boolean history) {}
    @GetMapping("/settings")
    public R<?> prefs() {
        var rows=db.query("SELECT alerts,history FROM buyer_preference WHERE user_id=?",
                (rs,n)->new Preferences(rs.getBoolean(1),rs.getBoolean(2)),uid());
        return R.ok(rows.isEmpty()?new Preferences(true,true):rows.get(0));
    }
    @PostMapping("/settings")
    @Transactional
    public R<?> prefs(@RequestBody Preferences p) {
        db.update("""
            INSERT INTO buyer_preference(user_id,alerts,history) VALUES(?,?,?)
            ON DUPLICATE KEY UPDATE alerts=?,history=?
            """,uid(),p.alerts,p.history,p.alerts,p.history);
        return R.ok();
    }

    record Text(String text) {}
    @PostMapping("/review/{id}")
    @Transactional
    public R<?> followup(@PathVariable long id,@RequestBody Text data) {
        String text=Objects.toString(data.text,"").strip();
        if(text.isEmpty()||text.length()>400)throw invalid("请填写 1 至 400 字追评");
        if(db.update("""
                INSERT IGNORE INTO review_followup(review_id,body)
                SELECT id,? FROM review WHERE id=? AND user_id=? AND is_hidden=0
                """,text,id,uid())==0) throw invalid("评价不存在或已追评");
        return R.ok();
    }

    @GetMapping("/bills")
    public R<?> bills(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="") String q) {
        return R.ok(db.queryForList("""
            SELECT o.order_no orderNo,o.pay_amount paid,o.status,o.pay_time paidAt,
              COALESCE((SELECT SUM(r.amount) FROM refund r WHERE r.order_id=o.id AND r.status=3),0) refunded,
              i.created_at appliedAt, i.reply, p.state invoiceState,p.document,i.title FROM `order` o
            LEFT JOIN invoice_request i ON i.order_id=o.id LEFT JOIN invoice_progress p ON p.order_id=o.id
            WHERE o.user_id=? AND o.pay_status IN (1,2) AND o.order_no LIKE ? ORDER BY o.id DESC LIMIT 100 OFFSET ?
            """,uid(),"%"+q+"%",offset(page,100)));
    }
    @PostMapping("/invoice/{no}")
    @Transactional
    public R<?> invoice(@PathVariable String no,@RequestBody Text data) {
        String title=Objects.toString(data.text,"").strip();
        if(title.isBlank()||title.length()>80)throw invalid("请填写发票抬头");
        var orders=db.queryForList("SELECT id FROM `order` WHERE user_id=? AND order_no=? AND status=5 AND pay_status=1 AND pay_amount>0 FOR UPDATE",uid(),no);
        if(orders.isEmpty()) throw invalid("订单暂不可申请开票");
        Object id=orders.get(0).get("id");
        if(db.update("INSERT IGNORE INTO invoice_request(order_id,title) VALUES(?,?)",id,title)==0) {
            if(db.update("UPDATE invoice_progress SET state='pending',note=NULL,document=NULL WHERE order_id=? AND state IN ('more','rejected')",id)==0)
                throw invalid("开票申请已提交");
            db.update("UPDATE invoice_request SET title=?,handled_at=NULL,reply=NULL WHERE order_id=?",title,id);
        } else db.update("INSERT INTO invoice_progress(order_id,state) VALUES(?,'pending')",id);
        return R.ok();
    }
}
