package com.xianguoji.server.module.promo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xianguoji.server.module.promo.entity.GroupBuyActivity;
import org.apache.ibatis.annotations.Mapper;

import com.xianguoji.server.module.promo.vo.GroupBuyActivityVO;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface GroupBuyActivityMapper extends BaseMapper<GroupBuyActivity> {
    // 每页一次读取商品、价格和各团状态。参与人数和成团数直接从业务记录汇总。
    @Select("""
        <script>
        SELECT a.id, a.product_id, a.sku_id, p.name AS product_name, p.main_image, a.group_price,
               s.spec_name, s.stock AS sku_stock, s.price AS single_price, s.original_price, a.group_size, a.valid_hours, a.start_time, a.end_time,
               COUNT(j.id) AS total_join_count, COUNT(DISTINCT CASE WHEN g.status=2 THEN g.id END) AS success_count,
               a.status, COUNT(DISTINCT CASE WHEN g.status=1 THEN g.id END) AS ongoing_count,
               COUNT(DISTINCT CASE WHEN g.status=2 THEN g.id END) AS instance_success_count,
               COUNT(DISTINCT CASE WHEN g.status=3 THEN g.id END) AS instance_failed_count, a.created_at
        FROM group_buy_activity a
        LEFT JOIN product p ON p.id=a.product_id LEFT JOIN product_sku s ON s.id=a.sku_id
        LEFT JOIN group_buy_instance g ON g.activity_id=a.id
        LEFT JOIN group_buy_participant j ON j.instance_id=g.id
        WHERE a.id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        GROUP BY a.id, p.id, s.id ORDER BY a.created_at DESC, a.id DESC
        </script>
        """)
    List<GroupBuyActivityVO> details(@Param("ids") List<Long> ids);

}
