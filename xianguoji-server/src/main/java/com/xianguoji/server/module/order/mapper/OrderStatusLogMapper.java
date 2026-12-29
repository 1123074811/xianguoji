package com.xianguoji.server.module.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.order.entity.OrderStatusLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OrderStatusLogMapper extends BaseMapper<OrderStatusLog> {
    @org.apache.ibatis.annotations.Insert("""
        INSERT INTO message(user_id,type,title,content,link_url)
        SELECT user_id,2,#{title},CONCAT('订单 ',order_no,' · ',#{note}),
               CONCAT('/pagesB/order-detail/index?orderNo=',order_no)
        FROM `order` WHERE id=#{id}
        """)
    void notifyBuyer(@org.apache.ibatis.annotations.Param("id") Long id,
                     @org.apache.ibatis.annotations.Param("title") String title,
                     @org.apache.ibatis.annotations.Param("note") String note);
}
