package com.xianguoji.server.module.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.order.entity.OrderItem;
import org.apache.ibatis.annotations.Mapper;

import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderItemMapper extends BaseMapper<OrderItem> {
    @Select("""
        SELECT i.* FROM order_item i JOIN `order` o ON i.order_id=o.id
        WHERE i.id=#{itemId} AND o.id=#{orderId} AND o.user_id=#{userId}
          AND o.status=5 AND o.pay_status=1 FOR UPDATE
        """)
    OrderItem lockForReview(@Param("itemId") Long itemId, @Param("orderId") Long orderId, @Param("userId") Long userId);

}
