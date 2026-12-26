package com.xianguoji.server.module.catalog.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.xianguoji.server.module.catalog.entity.Product;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ProductMapper extends BaseMapper<Product> {
    /** 只读投影。销量按实付明细计算，分页排序也使用同一个别名。 */
    static LambdaQueryWrapper<Product> paidProducts() {
        return new QueryWrapper<Product>().select("""
            id, name, subtitle, category_id, main_image, video_url, description,
            min_price, max_price, total_stock, is_recommend, support_delivery, support_pickup,
            status, stock_warn_threshold, sort, created_at, updated_at,
            (SELECT COALESCE(SUM(i.quantity),0) FROM order_item i JOIN `order` o ON o.id=i.order_id
             WHERE i.product_id=product.id AND o.pay_status=1) AS sales
            """).lambda();
    }
}
