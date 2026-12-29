package com.xianguoji.server.module.buyer;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class SubscriptionJob {
    private final JdbcTemplate db;

    // 同一事务内锁定、写入站内信并消耗一次性订阅。暂停期间不消耗订阅。
    @Scheduled(fixedDelayString="${buyer.alert-delay-ms:60000}",initialDelay=5000)
    @Transactional
    public void deliver() {
        var rows=db.queryForList("""
            SELECT w.user_id,w.sku_id,w.kind,s.product_id,s.price,s.spec_name,p.name FROM sku_subscription w
            JOIN product_sku s ON s.id=w.sku_id AND s.status=1 AND s.stock>0
            JOIN product p ON p.id=s.product_id AND p.status=1
            LEFT JOIN buyer_preference b ON b.user_id=w.user_id
            WHERE COALESCE(b.alerts,1)=1 AND (w.kind='stock' OR s.price<w.price)
            LIMIT 100 FOR UPDATE OF w SKIP LOCKED
            """);
        for(var row:rows) {
            String title="stock".equals(row.get("kind"))?"订阅商品已到货":"订阅商品降价了";
            String content=row.get("name")+" · "+row.get("spec_name")+"　¥"+row.get("price");
            String url="/pagesA/goods-detail/index?id="+row.get("product_id")+"&skuId="+row.get("sku_id");
            db.update("INSERT INTO message(user_id,type,title,content,link_url) VALUES(?,3,?,?,?)",
                    row.get("user_id"),title,content,url);
            db.update("DELETE FROM sku_subscription WHERE user_id=? AND sku_id=?",row.get("user_id"),row.get("sku_id"));
        }
    }
}
