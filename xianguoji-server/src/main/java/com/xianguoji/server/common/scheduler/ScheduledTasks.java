package com.xianguoji.server.common.scheduler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.xianguoji.server.common.enums.OrderStatus;
import com.xianguoji.server.module.order.entity.Order;
import com.xianguoji.server.module.order.mapper.OrderMapper;
import com.xianguoji.server.module.order.service.OrderService;
import com.xianguoji.server.module.promo.service.GroupBuyService;
import com.xianguoji.server.module.user.entity.Footprint;
import com.xianguoji.server.module.user.entity.User;
import com.xianguoji.server.module.promo.entity.UserCoupon;
import com.xianguoji.server.module.user.mapper.FootprintMapper;
import com.xianguoji.server.module.promo.mapper.UserCouponMapper;
import com.xianguoji.server.module.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledTasks {

    private final OrderMapper orderMapper;
    private final OrderService orderService;
    private final UserCouponMapper userCouponMapper;
    private final UserMapper userMapper;
    private final FootprintMapper footprintMapper;
    private final GroupBuyService groupBuyService;

    /**
     * 每1分钟：取消超过15分钟未支付订单
     */
    @Scheduled(cron = "0 */1 * * * *")
    public void cancelUnpaidOrders() {
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(15);
        List<Order> orders = orderMapper.selectList(
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getStatus, OrderStatus.PENDING_PAY.getCode())
                        .eq(Order::getPayStatus, 0)
                        .lt(Order::getCreatedAt, threshold));

        for (Order order : orders) {
            try {
                // 每单独立事务，锁定后重新检查状态与超时时间。
                orderService.cancelExpiredOrder(order.getOrderNo(), threshold);
            } catch (RuntimeException ex) {
                log.error("超时订单取消失败 orderNo={}", order.getOrderNo(), ex);
            }
        }
    }

    /**
     * 每5分钟：拼团实例过期扫描 + 活动过期自动关闭
     */
    @Scheduled(cron = "0 */5 * * * *")
    public void scanGroupBuyExpired() {
        groupBuyService.scanExpiredInstances();
        groupBuyService.scanExpiredActivities();
    }

    /**
     * 每天凌晨3点：用户优惠券过期标记
     */
    @Scheduled(cron = "0 0 3 * * *")
    public void expireUserCoupons() {
        userCouponMapper.update(null, new LambdaUpdateWrapper<UserCoupon>()
                .eq(UserCoupon::getStatus, 0)
                .lt(UserCoupon::getExpireAt, LocalDateTime.now())
                .set(UserCoupon::getStatus, 2));
        log.info("已标记过期优惠券");
    }

    /**
     * 每天凌晨4点：用户标签更新（30天无下单 → silent）
     * 单 SQL 替代 N+1 循环
     */
    @Scheduled(cron = "0 0 4 * * *")
    public void updateUserTags() {
        LocalDateTime threshold = LocalDateTime.now().minusDays(30);
        userMapper.updateToSilent(threshold);
        log.info("用户标签更新完成");
    }

    /**
     * 每月1日凌晨：清理30天前的浏览足迹
     */
    @Scheduled(cron = "0 0 1 1 * *")
    public void cleanOldFootprints() {
        LocalDateTime threshold = LocalDateTime.now().minusDays(30);
        footprintMapper.delete(new LambdaQueryWrapper<Footprint>().lt(Footprint::getViewedAt, threshold));
        log.info("已清理30天前的浏览足迹");
    }
}
