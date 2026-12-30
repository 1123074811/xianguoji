package com.xianguoji.server.module.promo.service.impl;

import com.xianguoji.server.module.shop.service.DeliveryWindows;
import com.xianguoji.server.common.config.DemoMode;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xianguoji.server.common.enums.OrderStatus;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.util.OrderNoUtil;
import com.xianguoji.server.common.util.PickupCodeUtil;
import com.xianguoji.server.common.util.StockRedisHelper;
import com.xianguoji.server.common.websocket.WsNotificationService;
import com.xianguoji.server.module.catalog.entity.Product;
import com.xianguoji.server.module.catalog.entity.ProductSku;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.catalog.mapper.ProductSkuMapper;
import com.xianguoji.server.module.order.entity.Order;
import com.xianguoji.server.module.order.entity.Refund;
import com.xianguoji.server.module.order.mapper.RefundMapper;
import com.xianguoji.server.module.order.entity.OrderItem;
import com.xianguoji.server.module.order.entity.OrderStatusLog;
import com.xianguoji.server.module.order.mapper.OrderItemMapper;
import com.xianguoji.server.module.order.mapper.OrderMapper;
import com.xianguoji.server.module.order.mapper.OrderStatusLogMapper;
import com.xianguoji.server.module.promo.dto.GroupBuyLaunchDto;
import com.xianguoji.server.module.promo.dto.GroupBuyJoinDto;
import com.xianguoji.server.module.promo.entity.GroupBuyActivity;
import com.xianguoji.server.module.promo.entity.GroupBuyInstance;
import com.xianguoji.server.module.promo.entity.GroupBuyParticipant;
import com.xianguoji.server.module.promo.mapper.GroupBuyActivityMapper;
import com.xianguoji.server.module.promo.mapper.GroupBuyInstanceMapper;
import com.xianguoji.server.module.promo.mapper.GroupBuyParticipantMapper;
import com.xianguoji.server.module.promo.service.GroupBuyService;
import com.xianguoji.server.module.promo.vo.GroupBuyActivityVO;
import com.xianguoji.server.module.promo.vo.GroupBuyInstanceVO;
import com.xianguoji.server.module.user.entity.UserAddress;
import com.xianguoji.server.module.user.entity.User;
import com.xianguoji.server.module.user.mapper.UserMapper;
import com.xianguoji.server.module.user.mapper.UserAddressMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroupBuyServiceImpl implements GroupBuyService {

    private static final String SHARE_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RNG = new SecureRandom();

    private final com.xianguoji.server.module.catalog.service.Inventory inventory;
    private final com.xianguoji.server.module.shop.mapper.ShopMapper shopMapper;
    private final DemoMode demoMode;
    private final GroupBuyActivityMapper activityMapper;
    private final GroupBuyInstanceMapper instanceMapper;
    private final GroupBuyParticipantMapper participantMapper;
    private final OrderMapper orderMapper;
    private final RefundMapper refundMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderStatusLogMapper statusLogMapper;
    private final ProductMapper productMapper;
    private final ProductSkuMapper skuMapper;
    private final UserMapper userMapper;
    private final UserAddressMapper addressMapper;
    private final com.xianguoji.server.module.shop.mapper.DeliverySettingMapper deliverySettingMapper;
    private final com.xianguoji.server.module.shop.mapper.PickupPointMapper pickupPointMapper;
    private final StockRedisHelper stockRedisHelper;
    private final WsNotificationService wsNotificationService;

    @Override
    public PageVO<GroupBuyActivityVO> getGroupBuyPage(Integer page, Integer size) {
        return activityPage(page, size, currentActivities());
    }

    @Override
    public PageVO<GroupBuyActivityVO> getAdminGroupBuyPage(Integer page, Integer size, Integer status) {
        var filter = new LambdaQueryWrapper<GroupBuyActivity>();
        if (status != null) filter.eq(GroupBuyActivity::getStatus, status);
        return activityPage(page, size, filter);
    }

    private LambdaQueryWrapper<GroupBuyActivity> currentActivities() {
        var now = LocalDateTime.now();
        return new LambdaQueryWrapper<GroupBuyActivity>().eq(GroupBuyActivity::getStatus, 1)
                .le(GroupBuyActivity::getStartTime, now).gt(GroupBuyActivity::getEndTime, now);
    }

    private PageVO<GroupBuyActivityVO> activityPage(int page, int size, LambdaQueryWrapper<GroupBuyActivity> filter) {
        var result = activityMapper.selectPage(new Page<>(page, size), filter.select(GroupBuyActivity::getId)
                .orderByDesc(GroupBuyActivity::getCreatedAt).orderByDesc(GroupBuyActivity::getId));
        var ids = result.getRecords().stream().map(GroupBuyActivity::getId).toList();
        return new PageVO<>(result.getTotal(), ids.isEmpty() ? List.of() : activityMapper.details(ids), page, size);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long launch(Long uid, GroupBuyLaunchDto dto) {
        String key = dto.getRequestKey();
        if (key != null) {
            String hash = fingerprint(dto);
            instanceMapper.claim(uid, key, hash);
            var saved = instanceMapper.checkout(uid, key);
            if (!hash.equals(saved.requestHash()))
                throw new BizException(ResultCode.CONFLICT, "结算信息已变化，请重新开团");
            if (saved.instanceId() != null) return saved.instanceId();
        }
        GroupBuyActivity activity = active(dto.getActivityId());
        // 兼容尚未携带结算编号的客户端。同一活动的开团操作由 active 的行锁串行化。
        if (key == null && instanceMapper.unpaidLaunch(uid, activity.getId()) > 0)
            throw new BizException(ResultCode.CONFLICT, "该活动已有待付款的拼团，请在订单中查看");
        reserve(activity);

        GroupBuyInstance instance = new GroupBuyInstance();
        instance.setActivityId(activity.getId());
        instance.setLeaderId(uid);
        instance.setCurrentSize(1);
        instance.setTargetSize(activity.getGroupSize());
        instance.setStatus(1);
        LocalDateTime expires = LocalDateTime.now().plusHours(activity.getValidHours());
        instance.setExpireAt(expires.isBefore(activity.getEndTime()) ? expires : activity.getEndTime());
        instance.setShareCode(generateUniqueShareCode());
        instanceMapper.insert(instance);

        GroupBuyParticipant participant = new GroupBuyParticipant();
        participant.setInstanceId(instance.getId());
        participant.setUserId(uid);
        participant.setIsLeader(1);
        participant.setJoinedAt(LocalDateTime.now());
        participantMapper.insert(participant);

        String orderNo = createGroupBuyOrder(uid, activity, instance.getId(), dto);
        participant.setOrderId(getOrderId(orderNo));
        participantMapper.updateById(participant);

        activity.setTotalJoinCount(activity.getTotalJoinCount() + 1);
        activityMapper.updateById(activity);

        if (key != null && instanceMapper.complete(uid, key, instance.getId()) != 1)
            throw new BizException(ResultCode.CONFLICT, "开团请求已处理");
        notifyGroup("LAUNCH", instance, 1);
        return instance.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long join(Long uid, Long instanceId, GroupBuyJoinDto dto) {
        GroupBuyInstance instance = lockGroup(instanceId);
        if (instance == null || instance.getStatus() != 1) {
            throw new BizException(ResultCode.GROUP_BUY_ENDED, "拼团不存在或已结束");
        }
        if (!LocalDateTime.now().isBefore(instance.getExpireAt())) {
            throw new BizException(ResultCode.GROUP_BUY_ENDED, "拼团已过期");
        }
        if (instance.getLeaderId().equals(uid)) {
            throw new BizException(ResultCode.CONFLICT, "不能参加自己发起的拼团");
        }

        Long existing = participantMapper.selectCount(
                new LambdaQueryWrapper<GroupBuyParticipant>()
                        .eq(GroupBuyParticipant::getInstanceId, instanceId)
                        .eq(GroupBuyParticipant::getUserId, uid));
        if (existing > 0) throw new BizException(ResultCode.CONFLICT, "已参团");

        GroupBuyActivity activity = active(instance.getActivityId());
        reserve(activity);

        GroupBuyParticipant participant = new GroupBuyParticipant();
        participant.setInstanceId(instanceId);
        participant.setUserId(uid);
        participant.setIsLeader(0);
        participant.setJoinedAt(LocalDateTime.now());
        participantMapper.insert(participant);

        int instanceRows = instanceMapper.update(null, new LambdaUpdateWrapper<GroupBuyInstance>()
                .eq(GroupBuyInstance::getId, instanceId)
                .eq(GroupBuyInstance::getStatus, 1)
                .lt(GroupBuyInstance::getCurrentSize, instance.getTargetSize())
                .setSql("current_size = current_size + 1"));
        if (instanceRows == 0) {
            throw new BizException(ResultCode.GROUP_BUY_ENDED, "拼团已满或已结束");
        }

        String orderNo = createGroupBuyOrder(uid, activity, instanceId, dto);
        participant.setOrderId(getOrderId(orderNo));
        participantMapper.updateById(participant);

        activity.setTotalJoinCount(activity.getTotalJoinCount() + 1);
        activityMapper.updateById(activity);

        notifyGroup("JOIN", instance, instance.getCurrentSize()+1);
        return instanceId;
    }

    @Override
    public GroupBuyInstanceVO getInstanceDetail(Long instanceId) {
        GroupBuyInstance instance = instanceMapper.selectById(instanceId);
        if (instance == null) throw new BizException(ResultCode.NOT_FOUND);
        return toInstanceVO(instance);
    }

    @Override
    public GroupBuyInstanceVO getInstanceByShareCode(String shareCode) {
        if (shareCode == null || shareCode.isBlank()) throw new BizException(ResultCode.NOT_FOUND);
        GroupBuyInstance instance = instanceMapper.selectOne(
                new LambdaQueryWrapper<GroupBuyInstance>()
                        .eq(GroupBuyInstance::getShareCode, shareCode.toUpperCase())
                        .last("LIMIT 1"));
        if (instance == null) throw new BizException(ResultCode.NOT_FOUND, "拼团不存在");
        return toInstanceVO(instance);
    }

    @Override
    public GroupBuyActivityVO getActivityByProduct(Long productId) {
        var activity = activityMapper.selectOne(currentActivities().eq(GroupBuyActivity::getProductId, productId)
                .orderByDesc(GroupBuyActivity::getCreatedAt).orderByDesc(GroupBuyActivity::getId).last("LIMIT 1"));
        return activity == null ? null : activityMapper.details(List.of(activity.getId())).stream().findFirst().orElse(null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void scanExpiredInstances() {
        List<GroupBuyInstance> expired = instanceMapper.selectList(
                new LambdaQueryWrapper<GroupBuyInstance>()
                        .eq(GroupBuyInstance::getStatus, 1)
                        .lt(GroupBuyInstance::getExpireAt, LocalDateTime.now()));

        for (GroupBuyInstance inst : expired) {
            // 仅当仍为"拼团中"时才能转为失败
            int rows = instanceMapper.update(null, new LambdaUpdateWrapper<GroupBuyInstance>()
                    .eq(GroupBuyInstance::getId, inst.getId())
                    .eq(GroupBuyInstance::getStatus, 1)
                    .set(GroupBuyInstance::getStatus, 3));
            if (rows == 0) continue;

            handleInstanceFailure(inst);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void scanExpiredActivities() {
        List<GroupBuyActivity> expired = activityMapper.selectList(
                new LambdaQueryWrapper<GroupBuyActivity>()
                        .eq(GroupBuyActivity::getStatus, 1)
                        .lt(GroupBuyActivity::getEndTime, LocalDateTime.now()));

        for (GroupBuyActivity activity : expired) {
            int rows = activityMapper.update(null, new LambdaUpdateWrapper<GroupBuyActivity>()
                    .eq(GroupBuyActivity::getId, activity.getId())
                    .eq(GroupBuyActivity::getStatus, 1)
                    .set(GroupBuyActivity::getStatus, 0));
            if (rows == 0) continue;

            log.info("拼团活动{}已过期，自动关闭", activity.getId());

            // WS通知商家
            Product product = productMapper.selectById(activity.getProductId());
            String pname = product != null ? product.getName() : ("#" + activity.getProductId());
            try {
                wsNotificationService.notifyMarketing("拼团活动已到期",
                        "「" + pname + "」拼团活动已到期自动关闭，未成团的订单将自动取消或退款",
                        "/campaign");
            } catch (RuntimeException e) {
                log.warn("拼团活动到期通知推送失败 activityId={}", activity.getId(), e);
            }
        }
    }

    /**
     * 拼团失败：取消未支付订单，完成已支付订单的模拟退款，提交后回补缓存库存。
     */
    private void handleInstanceFailure(GroupBuyInstance inst) {
        List<Order> orders = orderMapper.selectList(
                new LambdaQueryWrapper<Order>().eq(Order::getGroupBuyInstanceId, inst.getId()).last("FOR UPDATE"));

        for (Order candidate : orders) {
            Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                    .eq(Order::getId, candidate.getId()).last("FOR UPDATE"));
            // 已是终态的不处理
            Integer st = order.getStatus();
            if (st == null) continue;
            if (st == OrderStatus.CANCELLED.getCode()
                    || st == OrderStatus.REFUNDED.getCode()
                    || st == OrderStatus.COMPLETED.getCode()) {
                continue;
            }

            boolean alreadyPaid = order.getPayStatus() != null && order.getPayStatus() == 1;
            if (alreadyPaid) demoMode.requireMockRefund(order.getPayMethod());
            int targetStatus = alreadyPaid
                    ? OrderStatus.REFUNDED.getCode()
                    : OrderStatus.CANCELLED.getCode();
            String reason = alreadyPaid ? "拼团失败，支付金额已原路退回" : "拼团失败，自动取消";

            int upd = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .eq(Order::getStatus, st)
                    .eq(Order::getPayStatus, order.getPayStatus())
                    .set(Order::getStatus, targetStatus)
                    .set(Order::getPayStatus, alreadyPaid ? 2 : 0)
                    .set(Order::getCancelReason, reason));
            if (upd == 0) continue;
            if (alreadyPaid) {
                Refund refund = refundMapper.selectOne(new LambdaQueryWrapper<Refund>()
                        .eq(Refund::getOrderId, order.getId()).in(Refund::getStatus, 0, 1));
                boolean existing = refund != null;
                if (!existing) {
                    refund = new Refund();
                    refund.setRefundNo(OrderNoUtil.genRefundNo());
                    refund.setOrderId(order.getId());
                    refund.setUserId(order.getUserId());
                    refund.setType(1);
                    refund.setAmount(order.getPayAmount());
                }
                refund.setReason("拼团失败，模拟退款完成");
                refund.setStatus(3);
                refund.setRefundChannel("MOCK");
                refund.setRefundTransactionId("MOCK_REFUND_" + refund.getRefundNo());
                refund.setHandledAt(LocalDateTime.now());
                if (existing) refundMapper.updateById(refund); else refundMapper.insert(refund);
            }

            statusLogMapper.notifyBuyer(order.getId(), "拼团已结束", reason);
            statusLogMapper.insert(new OrderStatusLog() {{
                setOrderId(order.getId());
                setFromStatus(st);
                setToStatus(targetStatus);
                setOperatorType(3);
                setRemark(reason);
            }});

            List<OrderItem> items = orderItemMapper.selectList(
                    new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, order.getId()));
            for (OrderItem oi : items) {
                skuMapper.update(null, new LambdaUpdateWrapper<ProductSku>()
                        .eq(ProductSku::getId, oi.getSkuId())
                        .setSql("stock = stock + " + oi.getQuantity()
                                + ", sales = GREATEST(sales - " + oi.getQuantity() + ", 0)"));
                stockRedisHelper.restoreAfterCommit(oi.getSkuId(), oi.getQuantity());
                inventory.record(oi.getSkuId(),oi.getQuantity(),"release");
            }
        }

        instanceMapper.update(null,new LambdaUpdateWrapper<GroupBuyInstance>()
                .eq(GroupBuyInstance::getId,inst.getId()).set(GroupBuyInstance::getCurrentSize,0));
        participantMapper.delete(new LambdaQueryWrapper<GroupBuyParticipant>().eq(GroupBuyParticipant::getInstanceId,inst.getId()));
        log.info("拼团实例{}失败，已处理 {} 笔关联订单", inst.getId(), orders.size());

        notifyGroup("FAIL", inst, 0);
    }

    private void notifyGroup(String event, GroupBuyInstance group, int size) {
        var activity = activityMapper.selectById(group.getActivityId());
        var product = activity == null ? null : productMapper.selectById(activity.getProductId());
        String name = product == null ? "#" + group.getActivityId() : product.getName();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try {
                    wsNotificationService.notifyGroupBuyEvent(event, group.getId(), name, size, group.getTargetSize());
                } catch (RuntimeException ex) {
                    log.warn("拼团通知推送失败 instanceId={}", group.getId(), ex);
                }
            }
        });
    }

    @Override
    public Map<String, Object> getStats() {
        var row = instanceMapper.summary();
        String rate = row.instances() == 0 ? "—" :
                String.format(java.util.Locale.ROOT, "%.1f%%", row.success() * 100.0 / row.instances());
        Map<String, Object> stats = Map.of("activeActivityCount", row.active(), "totalActivity", row.activities(),
                "instanceTotal", row.instances(), "instanceOngoing", row.ongoing(), "instanceSuccess", row.success(),
                "instanceFailed", row.failed(), "totalJoinCount", row.joined(), "totalSuccessGroups", row.success(),
                "successRate", rate, "revenue", row.revenue());
        return stats;
    }

    private String generateUniqueShareCode() {
        for (int attempt = 0; attempt < 8; attempt++) {
            String code = randomShareCode();
            Long exists = instanceMapper.selectCount(
                    new LambdaQueryWrapper<GroupBuyInstance>().eq(GroupBuyInstance::getShareCode, code));
            if (exists == null || exists == 0) return code;
        }
        // 兜底：加入时间戳
        return randomShareCode() + Long.toString(System.currentTimeMillis() % 1000);
    }

    private String randomShareCode() {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(SHARE_CODE_ALPHABET.charAt(RNG.nextInt(SHARE_CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    private GroupBuyInstanceVO toInstanceVO(GroupBuyInstance instance) {
        User leader = userMapper.selectById(instance.getLeaderId());
        List<GroupBuyParticipant> participants = participantMapper.selectList(
                new LambdaQueryWrapper<GroupBuyParticipant>()
                        .eq(GroupBuyParticipant::getInstanceId, instance.getId())
                        .orderByDesc(GroupBuyParticipant::getIsLeader));

        List<GroupBuyInstanceVO.ParticipantVO> pVOs = participants.stream().map(p -> {
            User u = userMapper.selectById(p.getUserId());
            return GroupBuyInstanceVO.ParticipantVO.builder()
                    .userId(p.getUserId())
                    .nickname(u != null ? u.getNickname() : "")
                    .avatar(u != null ? u.getAvatar() : "")
                    .isLeader(p.getIsLeader())
                    .joinedAt(p.getJoinedAt())
                    .build();
        }).toList();

        GroupBuyActivity activity = activityMapper.selectById(instance.getActivityId());
        Product product = activity != null ? productMapper.selectById(activity.getProductId()) : null;

        return GroupBuyInstanceVO.builder()
                .id(instance.getId())
                .activityId(instance.getActivityId())
                .leaderId(instance.getLeaderId())
                .leaderName(leader != null ? leader.getNickname() : "")
                .leaderAvatar(leader != null ? leader.getAvatar() : "")
                .currentSize(instance.getCurrentSize())
                .targetSize(instance.getTargetSize())
                .status(instance.getStatus())
                .expireAt(instance.getExpireAt())
                .successAt(instance.getSuccessAt())
                .shareCode(instance.getShareCode())
                .productId(activity != null ? activity.getProductId() : null)
                .skuId(activity != null ? activity.getSkuId() : null)
                .productName(product != null ? product.getName() : "")
                .mainImage(product != null ? product.getMainImage() : "")
                .groupPrice(activity != null && activity.getGroupPrice() != null
                        ? activity.getGroupPrice().toPlainString() : null)
                .groupSize(activity != null ? activity.getGroupSize() : instance.getTargetSize())
                .participants(pVOs)
                .build();
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private static String fingerprint(GroupBuyLaunchDto dto) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(JSON.writeValueAsBytes(dto)));
        } catch (java.security.NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private String createGroupBuyOrder(Long uid, GroupBuyActivity activity, Long instanceId,
                                        GroupBuyJoinDto dto) {
        return persistGroupBuyOrder(uid, activity, instanceId, dto.getDeliveryType(), dto.getDeliveryTime(),
                dto.getAddressId(), dto.getPickupPointId(), dto.getPayMethod(), dto.getUserRemark(), dto.getExpectedAmount(), dto instanceof GroupBuyLaunchDto ? "拼团下单" : "参团下单");
    }

    private String persistGroupBuyOrder(Long uid, GroupBuyActivity activity, Long instanceId,
                                        Integer deliveryType, String deliveryTime, Long addressId,
                                        Long pickupPointId, String payMethod, String userRemark,
                                        BigDecimal expected, String logRemark) {
        Product product = productMapper.selectById(activity.getProductId());
        ProductSku sku = resolveActivitySku(activity);

        String orderNo = OrderNoUtil.gen();
        var setting = deliverySetting(deliveryType);
        DeliveryWindows.requireMinimum(activity.getGroupPrice(), setting);
        BigDecimal fee = DeliveryWindows.fee(activity.getGroupPrice(), setting);
        BigDecimal payAmount = activity.getGroupPrice().add(fee);
        if (expected!=null && expected.compareTo(payAmount)!=0)
            throw new BizException(ResultCode.CONFLICT,"拼团价格或配送费已变化，请重新确认");

        Order order = new Order();
        order.setOrderNo(orderNo);
        order.setUserId(uid);
        order.setStatus(OrderStatus.PENDING_PAY.getCode());
        order.setPayStatus(0);
        order.setDeliveryType(deliveryType != null ? deliveryType : 1);
        order.setGoodsAmount(activity.getGroupPrice());
        order.setDeliveryFee(fee);
        order.setPayAmount(payAmount);
        order.setGroupBuyInstanceId(instanceId);
        order.setPayMethod(payMethod);
        order.setUserRemark(userRemark);

        if (order.getDeliveryType() == 2) {
            var point = pickupPointId == null ? null : pickupPointMapper.selectById(pickupPointId);
            if (point == null || !Integer.valueOf(1).equals(point.getStatus()))
                throw new BizException(ResultCode.BIZ_ERROR, "自提点不可用");
            order.setPickupPointId(pickupPointId);
            order.setPickupCode(PickupCodeUtil.gen());
        } else {
            if (order.getDeliveryType() != 1 || addressId == null)
                throw new BizException(ResultCode.PARAM_ERROR, "请选择配送方式和收货地址");
            UserAddress addr = addressMapper.selectById(addressId);
            if (addr == null || !uid.equals(addr.getUserId())) {
                throw new BizException(ResultCode.NOT_FOUND, "收货地址不存在");
            }
            order.setDeliveryTime(DeliveryWindows.validate(setting, addr, deliveryTime));
            order.setAddressId(addr.getId());
            order.setConsignee(addr.getConsignee());
            order.setConsigneePhone(addr.getPhone());
            order.setConsigneeAddress(addr.getProvince() + addr.getCity() + addr.getDistrict() + addr.getDetail());
        }

        orderMapper.insert(order);

        OrderItem oi = new OrderItem();
        oi.setOrderId(order.getId());
        oi.setProductId(product.getId());
        oi.setSkuId(sku.getId());
        oi.setProductName(product.getName());
        oi.setSpecName(sku.getSpecName());
        oi.setImage(product.getMainImage());
        oi.setPrice(activity.getGroupPrice());
        oi.setOriginalPrice(sku.getOriginalPrice());
        oi.setQuantity(1);
        oi.setSubtotal(activity.getGroupPrice());
        oi.setIsReviewed(0);
        orderItemMapper.insert(oi);

        OrderStatusLog slog = new OrderStatusLog();
        slog.setOrderId(order.getId());
        slog.setToStatus(OrderStatus.PENDING_PAY.getCode());
        slog.setOperatorType(1);
        slog.setOperatorId(uid);
        slog.setRemark(logRemark);
        statusLogMapper.insert(slog);

        return orderNo;
    }

    private Long getOrderId(String orderNo) {
        Order o = orderMapper.selectOne(new LambdaQueryWrapper<Order>().eq(Order::getOrderNo, orderNo));
        return o != null ? o.getId() : null;
    }

    private GroupBuyActivity active(Long id) {
        GroupBuyActivity a = activityMapper.selectOne(new LambdaQueryWrapper<GroupBuyActivity>()
                .eq(GroupBuyActivity::getId,id).last("FOR UPDATE"));
        LocalDateTime now = LocalDateTime.now();
        if (a==null || a.getStatus()!=1 || now.isBefore(a.getStartTime()) || !now.isBefore(a.getEndTime()))
            throw new BizException(ResultCode.GROUP_BUY_ENDED,"拼团不在活动时间内");
        var shop = shopMapper.selectById(1);
        if (shop==null || !Integer.valueOf(1).equals(shop.getIsOpen())) throw new BizException(ResultCode.SHOP_CLOSED);
        return a;
    }

    private ProductSku resolveActivitySku(GroupBuyActivity a) {
        ProductSku sku=skuMapper.selectById(a.getSkuId());
        if (sku==null || !Integer.valueOf(1).equals(sku.getStatus()) || !a.getProductId().equals(sku.getProductId()))
            throw new BizException(ResultCode.NOT_FOUND,"拼团规格已下架");
        return sku;
    }

    private void reserve(GroupBuyActivity a) {
        ProductSku sku=resolveActivitySku(a);
        if (!stockRedisHelper.reserve(sku.getId(),1) ||
                skuMapper.update(null,new LambdaUpdateWrapper<ProductSku>()
                        .eq(ProductSku::getId,sku.getId()).eq(ProductSku::getStatus,1)
                        .ge(ProductSku::getStock,1).setSql("stock=stock-1,sales=sales+1"))!=1 ||
                !Integer.valueOf(1).equals(productMapper.selectById(a.getProductId()).getStatus()))
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH);
        inventory.record(sku.getId(),-1,"group");
    }

    private com.xianguoji.server.module.shop.entity.DeliverySetting deliverySetting(Integer type) {
        if (Integer.valueOf(2).equals(type)) return null;
        if (!Integer.valueOf(1).equals(type)) throw new BizException(ResultCode.PARAM_ERROR);
        return deliverySettingMapper.selectById(1);
    }

    @Override
    public Map<String,Object> quote(Long id,int type) {
        var a=activityMapper.selectOne(currentActivities().eq(GroupBuyActivity::getId,id));
        if (a==null) throw new BizException(ResultCode.GROUP_BUY_ENDED);
        var setting=deliverySetting(type);
        var charge=DeliveryWindows.fee(a.getGroupPrice(),setting);
        return Map.of("activity",activityMapper.details(List.of(id)).get(0),
                "minOrderAmount",DeliveryWindows.minimum(setting),"deliveryFee",charge,"payAmount",a.getGroupPrice().add(charge));
    }

    @Override public String orderNumber(Long id,Long uid) { return instanceMapper.orderNumber(id,uid); }

    @Override public void lockForOrder(String no) { instanceMapper.lockForOrder(no); }
    private GroupBuyInstance lockGroup(Long id) {
        return instanceMapper.selectOne(new LambdaQueryWrapper<GroupBuyInstance>()
                .eq(GroupBuyInstance::getId,id).last("FOR UPDATE"));
    }

    @Override
    public void onPaid(Long id) {
        GroupBuyInstance group=lockGroup(id);
        if (group==null || group.getStatus()!=1 || !LocalDateTime.now().isBefore(group.getExpireAt()))
            throw new BizException(ResultCode.GROUP_BUY_ENDED,"拼团已结束");
        if (instanceMapper.readyCount(id)!=group.getTargetSize()) return;
        group.setStatus(2);
        group.setSuccessAt(LocalDateTime.now());
        notifyGroup("SUCCESS",group,group.getTargetSize());
        instanceMapper.updateById(group);
        activityMapper.update(null,new LambdaUpdateWrapper<GroupBuyActivity>()
                .eq(GroupBuyActivity::getId,group.getActivityId()).setSql("success_count=success_count+1"));
        for (Order item:orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .eq(Order::getGroupBuyInstanceId,id).eq(Order::getPayStatus,1).last("FOR UPDATE"))) {
            statusLogMapper.notifyBuyer(item.getId(),"已成团","团员已全部付款，等待商家接单");
        }
    }

    @Override
    public void requireSuccess(Long id) {
        if (id==null) return;
        GroupBuyInstance group=lockGroup(id);
        if (group==null || group.getStatus()!=2)
            throw new BizException(ResultCode.ORDER_STATUS_INVALID,"拼团尚未成功，暂不能履约或申请普通售后");
    }

    @Override
    public void leave(Long id,Long orderId,Long uid) {
        GroupBuyInstance group=lockGroup(id);
        if (group==null || group.getStatus()!=1) return;
        if (uid.equals(group.getLeaderId())) {
            group.setStatus(3);
            instanceMapper.updateById(group);
            handleInstanceFailure(group);
        } else if (participantMapper.delete(new LambdaQueryWrapper<GroupBuyParticipant>()
                .eq(GroupBuyParticipant::getInstanceId,id).eq(GroupBuyParticipant::getOrderId,orderId))==1) {
            group.setCurrentSize(group.getCurrentSize()-1);
            instanceMapper.updateById(group);
        }
    }

}
