package com.xianguoji.server.module.cart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.cart.entity.CartItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CartItemMapper extends BaseMapper<CartItem> {
    // uk_user_sku 串行化同一用户的新增和累加，事务内检查更新后的数量，超限即回滚。
    @Insert("""
        INSERT INTO cart_item(user_id,product_id,sku_id,quantity,selected)
        VALUES(#{uid},#{productId},#{skuId},#{delta},1)
        ON DUPLICATE KEY UPDATE quantity=quantity+#{delta},selected=1
        """)
    int increment(@Param("uid") long uid, @Param("productId") long productId,
                  @Param("skuId") long skuId, @Param("delta") int delta);

    @Select("SELECT quantity FROM cart_item WHERE user_id=#{uid} AND sku_id=#{skuId} FOR UPDATE")
    int lockedQuantity(@Param("uid") long uid, @Param("skuId") long skuId);

    @Select("SELECT COALESCE(SUM(quantity),0) FROM cart_item WHERE user_id=#{uid}")
    int quantitySum(@Param("uid") long uid);
}
