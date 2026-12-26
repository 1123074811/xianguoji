package com.xianguoji.server.module.promo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.promo.entity.GroupBuyInstance;
import org.apache.ibatis.annotations.Mapper;

import org.apache.ibatis.annotations.Select;

@Mapper
public interface GroupBuyInstanceMapper extends BaseMapper<GroupBuyInstance> {
    record Summary(long activities, long active, long instances, long ongoing, long success,
                   long failed, long joined, java.math.BigDecimal revenue) {}

    @Select("""
        SELECT (SELECT COUNT(*) FROM group_buy_activity),
               (SELECT COUNT(*) FROM group_buy_activity WHERE status=1 AND NOW() BETWEEN start_time AND end_time),
               COUNT(*), COUNT(CASE WHEN status=1 THEN 1 END), COUNT(CASE WHEN status=2 THEN 1 END),
               COUNT(CASE WHEN status=3 THEN 1 END),
               (SELECT COUNT(*) FROM group_buy_participant),
               (SELECT COALESCE(SUM(o.pay_amount),0) FROM `order` o
                JOIN group_buy_instance g ON g.id=o.group_buy_instance_id WHERE g.status=2 AND o.pay_status=1)
        FROM group_buy_instance
        """)
    Summary summary();
}
