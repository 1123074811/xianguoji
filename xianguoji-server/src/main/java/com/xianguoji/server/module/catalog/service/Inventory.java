package com.xianguoji.server.module.catalog.service;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.security.LoginContext;
import com.xianguoji.server.common.util.StockRedisHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class Inventory {
    private final JdbcTemplate db;
    private final StockRedisHelper cache;

    public record Change(long skuId,String kind,int quantity,int expected,String batch,
                         LocalDate expiry,String note,String requestId) {}

    // 业务扣减或释放 SKU 后，在同一事务内同步商品合计和可售流水。
    public void record(long sku,int delta,String kind) {
        if (db.update("""
            UPDATE product p JOIN product_sku s ON s.product_id=p.id
            SET p.total_stock=p.total_stock+? WHERE s.id=? AND p.total_stock+?>=0
            """,delta,sku,delta)!=1)
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH,"请核对商品与规格库存");
        db.update("""
            INSERT INTO stock_entry(sku_id,kind,delta,balance)
            SELECT id,?,?,stock FROM product_sku WHERE id=?
            """,kind,delta,sku);
    }

    @Transactional
    public void adjust(Change c) {
        if (c.requestId==null || !c.requestId.matches("[a-zA-Z0-9-]{10,72}") ||
            c.kind==null || c.quantity<0 || c.quantity>1000000 || c.note==null ||
            c.note.isBlank() || c.note.length()>160 || (c.batch!=null && c.batch.length()>64))
            throw new BizException(ResultCode.PARAM_ERROR,"请核对数量、批次和单据备注");
        var rows=db.queryForList("SELECT stock,product_id FROM product_sku WHERE id=? AND status=1 FOR UPDATE",c.skuId);
        if (rows.isEmpty()) throw new BizException(ResultCode.NOT_FOUND);
        if (db.queryForObject("SELECT COUNT(*) FROM stock_entry WHERE request_id=?",Integer.class,c.requestId)>0)
            return;
        int current=((Number)rows.get(0).get("stock")).intValue();
        if (current!=c.expected) throw new BizException(ResultCode.CONFLICT,"库存已变化，请刷新后重新核对");
        int delta=switch(c.kind) {
            case "receipt" -> {
                if (c.batch==null || c.batch.isBlank() || c.expiry==null || c.expiry.isBefore(LocalDate.now()))
                    throw new BizException(ResultCode.PARAM_ERROR,"请填写验收批次及有效期");
                yield c.quantity;
            }
            case "loss" -> -c.quantity;
            case "count" -> c.quantity-current;
            default -> throw new BizException(ResultCode.PARAM_ERROR);
        };
        if (delta==0 && !"count".equals(c.kind)) throw new BizException(ResultCode.PARAM_ERROR);
        if (current+delta<0 || (delta<0 && !cache.reserve(c.skuId,-delta)))
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH);
        if (delta!=0) {
            db.update("UPDATE product_sku SET stock=stock+? WHERE id=?",delta,c.skuId);
            if (db.update("UPDATE product SET total_stock=total_stock+? WHERE id=? AND total_stock+?>=0",
                    delta,rows.get(0).get("product_id"),delta)!=1) throw new BizException(ResultCode.STOCK_NOT_ENOUGH);
            if (delta>0) cache.restoreAfterCommit(c.skuId,delta);
        }
        db.update("""
            INSERT INTO stock_entry(sku_id,kind,delta,balance,batch,expiry,note,staff_id,request_id)
            VALUES(?,?,?,?,?,?,?,?,?)
            """, c.skuId,c.kind,delta,current+delta,c.batch,"receipt".equals(c.kind)?c.expiry:null,
            c.note,LoginContext.sid(),c.requestId);
    }
}
