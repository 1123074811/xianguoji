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
import java.util.*;

@RestController
@RequiredArgsConstructor
public class ReplacementController {
    private final com.xianguoji.server.module.catalog.service.Inventory inventory;
    private final JdbcTemplate db;
    private final com.xianguoji.server.common.util.OssService files;
    private final com.xianguoji.server.common.util.StockRedisHelper stock;
    private final com.xianguoji.server.module.order.mapper.OrderStatusLogMapper logs;

    public static int used(JdbcTemplate db,long item){
        return db.queryForObject("""
          SELECT COALESCE((SELECT SUM(l.quantity) FROM refund_line l JOIN refund r ON r.id=l.refund_id
            WHERE l.item_id=? AND r.status IN (0,1,3)),0) +
            COALESCE((SELECT SUM(quantity) FROM replacement_request WHERE item_id=? AND state<>'rejected'),0)
          """,Integer.class,item,item);
    }

    record Apply(long itemId,int quantity,String reason,String kind){}
    private static void require(boolean ok,String msg){
        if (!ok) throw new BizException(ResultCode.CONFLICT,msg);
    }
    @LoginRequired @PostMapping("/api/u/buyer/replacement/{no}") @Transactional
    public R<?> apply(@PathVariable String no,@RequestBody Apply a){
        var rows=db.queryForList("SELECT id FROM `order` WHERE order_no=? AND user_id=? AND status=5 AND pay_status=1 FOR UPDATE",no,LoginContext.uid());
        require(!rows.isEmpty(),"仅支持已完成的订单");
        long order=((Number)rows.get(0).get("id")).longValue();
        require(("replace".equals(a.kind)||"resend".equals(a.kind)) && a.reason!=null && !a.reason.isBlank() && a.reason.length()<=180,"请填写问题与补换货类型");
        int count=db.queryForObject("SELECT COALESCE(SUM(quantity),0) FROM order_item WHERE order_id=? AND id=?",Integer.class,order,a.itemId);
        require(db.queryForObject("SELECT COUNT(*) FROM refund r LEFT JOIN refund_line l ON l.refund_id=r.id WHERE r.order_id=? AND r.status=3 AND l.refund_id IS NULL",Integer.class,order)==0,"历史退款请联系人工核对");
        require(a.quantity>0 && a.quantity<=count-used(db,a.itemId),"可售后数量不足");
        db.update("INSERT INTO replacement_request(order_id,item_id,quantity,kind,reason) VALUES(?,?,?,?,?)",order,a.itemId,a.quantity,a.kind,a.reason);
        return R.ok();
    }
    @AdminRequired @GetMapping("/api/admin/replacements")
    public R<?> list(){
        return R.ok(db.queryForList("""
          SELECT r.id,o.order_no orderNo,r.state,r.kind,r.quantity,r.reason,i.product_name name,i.spec_name spec
          FROM replacement_request r JOIN `order` o ON r.order_id=o.id JOIN order_item i ON i.id=r.item_id
          WHERE r.state IN ('pending','sent') ORDER BY r.id LIMIT 100
          """));
    }
    record Decision(String state,String text){}
    @AdminRequired(roles={"owner","admin","packer"}) @PostMapping("/api/admin/replacements/{id}") @Transactional
    public R<?> reply(@PathVariable long id,@RequestBody Decision d){
        var rows=db.queryForList("SELECT r.*,i.product_id,i.sku_id FROM replacement_request r JOIN order_item i ON i.id=r.item_id WHERE r.id=? FOR UPDATE",id);
        require(!rows.isEmpty(),"申请不存在");
        var row=rows.get(0);
        String state=String.valueOf(row.get("state"));
        if(state.equals(d.state))return R.ok();
        require("pending".equals(state) && ("sent".equals(d.state)||"rejected".equals(d.state)),"处理状态已变更");
        require(d.text!=null&&!d.text.isBlank()&&d.text.length()<=180,"请填写交付安排或拒绝原因");
        if("sent".equals(d.state)){
            long sku=((Number)row.get("sku_id")).longValue();
            int count=((Number)row.get("quantity")).intValue();
            require(stock.reserve(sku,count) && db.update("UPDATE product_sku SET stock=stock-? WHERE id=? AND stock>=?",count,sku,count)==1,"库存不足");
            inventory.record(sku,-count,"replace");
        }
        db.update("UPDATE replacement_request SET state=?,reply=? WHERE id=?",d.state,d.text,id);
        logs.notifyBuyer(((Number)row.get("order_id")).longValue(),"补换货处理结果",d.text);
        return R.ok();
    }

    @LoginRequired @PostMapping("/api/u/buyer/received/{id}") @Transactional
    public R<?> received(@PathVariable long id){
        require(db.update("UPDATE replacement_request r JOIN `order` o ON r.order_id=o.id SET r.state='received' WHERE r.id=? AND o.user_id=? AND r.state='sent'",id,LoginContext.uid())==1,"请核对收货状态");
        return R.ok();
    }

    record Dispatch(String courier,String phone,String eta,String proof){}
    @AdminRequired @PostMapping("/api/admin/order/{no}/delivery") @Transactional
    public R<?> delivery(@PathVariable String no,@RequestBody Dispatch d){
        require(d.courier!=null&&!d.courier.isBlank()&&d.courier.length()<=20 && d.phone!=null&&d.phone.matches("[+0-9 -]{6,18}")
          &&d.eta!=null&&!d.eta.isBlank()&&d.eta.length()<=40,"请核对配送人、电话及预计送达时间");
        String proof=files.deliveryProof(d.proof);
        var orders=db.queryForList("SELECT id FROM `order` WHERE order_no=? AND delivery_type=1 AND status IN (2,3) FOR UPDATE",no);
        require(!orders.isEmpty(),"仅可更新备货中或配送中的订单");
        long id=((Number)orders.get(0).get("id")).longValue();
        db.update("UPDATE `order` SET courier_name=?,courier_phone=? WHERE id=?",d.courier,d.phone,id);
        db.update("INSERT INTO delivery_record(order_id,eta,proof) VALUES(?,?,?) ON DUPLICATE KEY UPDATE eta=VALUES(eta),proof=VALUES(proof)",id,d.eta,proof);
        logs.notifyBuyer(id,"配送信息更新","预计送达 "+d.eta);
        return R.ok();
    }
}
