package com.xianguoji.server.module.promo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.promo.entity.GroupBuyInstance;
import org.apache.ibatis.annotations.Mapper;

import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface GroupBuyInstanceMapper extends BaseMapper<GroupBuyInstance> {
    @Select("SELECT g.id FROM group_buy_instance g JOIN `order` o ON o.group_buy_instance_id=g.id WHERE o.order_no=#{no} FOR UPDATE")
    Long lockForOrder(String no);

    @Select("SELECT order_no FROM `order` WHERE group_buy_instance_id=#{id} AND user_id=#{uid} ORDER BY id DESC LIMIT 1")
    String orderNumber(@org.apache.ibatis.annotations.Param("id") Long id,@org.apache.ibatis.annotations.Param("uid") Long uid);

    @Select("SELECT id FROM `order` WHERE group_buy_instance_id=#{id} AND pay_status=1 AND status=1 FOR UPDATE")
    java.util.List<Long> lockPaidOrders(Long id);

    default int readyCount(Long id) {
        return lockPaidOrders(id).size();
    }

    record Checkout(String requestHash, Long instanceId) {}

    @Insert("""
        INSERT INTO group_checkout(user_id,request_key,request_hash) VALUES(#{uid},#{key},#{hash})
        ON DUPLICATE KEY UPDATE user_id=user_id
        """)
    void claim(@Param("uid") long uid, @Param("key") String key, @Param("hash") String hash);

    @Select("SELECT request_hash,instance_id FROM group_checkout WHERE user_id=#{uid} AND request_key=#{key} FOR UPDATE")
    Checkout checkout(@Param("uid") long uid, @Param("key") String key);

    @Update("UPDATE group_checkout SET instance_id=#{id} WHERE user_id=#{uid} AND request_key=#{key} AND instance_id IS NULL")
    int complete(@Param("uid") long uid, @Param("key") String key, @Param("id") long id);

    @Select("""
        SELECT COUNT(*) FROM group_buy_instance g JOIN `order` o ON o.group_buy_instance_id=g.id
        WHERE g.leader_id=#{uid} AND g.activity_id=#{activity} AND g.status=1 AND g.expire_at>NOW()
          AND o.user_id=#{uid} AND o.status=0 AND o.pay_status=0
        """)
    int unpaidLaunch(@Param("uid") long uid, @Param("activity") long activity);

    record Summary(long activities, long active, long instances, long ongoing, long success,
                   long failed, long joined, java.math.BigDecimal revenue) {}

    @Select("""
        SELECT (SELECT COUNT(*) FROM group_buy_activity),
               (SELECT COUNT(*) FROM group_buy_activity WHERE status=1 AND NOW() BETWEEN start_time AND end_time),
               COUNT(*), COUNT(CASE WHEN status=1 THEN 1 END), COUNT(CASE WHEN status=2 THEN 1 END),
               COUNT(CASE WHEN status=3 THEN 1 END),
               (SELECT COUNT(*) FROM group_buy_participant),
               (SELECT COALESCE(SUM((o.pay_amount - COALESCE((SELECT SUM(rf.amount) FROM refund rf WHERE rf.order_id=o.id AND rf.status=3),0))),0) FROM `order` o
                JOIN group_buy_instance g ON g.id=o.group_buy_instance_id WHERE g.status=2 AND o.pay_status=1)
        FROM group_buy_instance
        """)
    Summary summary();
}
