package com.xianguoji.server.module.order.service.impl;

import com.xianguoji.server.module.shop.service.DeliveryWindows;
import com.xianguoji.server.module.payment.PaymentBook;
import com.xianguoji.server.module.payment.PaymentChannel;
import com.alibaba.excel.EasyExcel;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xianguoji.server.common.enums.OrderStatus;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.common.security.LoginContext;
import com.xianguoji.server.common.util.OrderNoUtil;
import com.xianguoji.server.common.util.PickupCodeUtil;
import com.xianguoji.server.common.util.StockRedisHelper;
import com.xianguoji.server.module.cart.entity.CartItem;
import com.xianguoji.server.module.cart.service.CartLine;
import com.xianguoji.server.module.cart.mapper.CartItemMapper;
import com.xianguoji.server.module.catalog.entity.Product;
import com.xianguoji.server.module.catalog.entity.ProductSku;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.catalog.mapper.ProductSkuMapper;
import com.xianguoji.server.module.order.dto.*;
import com.xianguoji.server.module.order.entity.Order;
import com.xianguoji.server.module.order.entity.OrderItem;
import com.xianguoji.server.module.order.entity.OrderStatusLog;
import com.xianguoji.server.module.order.entity.Refund;
import com.xianguoji.server.module.order.mapper.OrderItemMapper;
import com.xianguoji.server.module.order.mapper.OrderMapper;
import com.xianguoji.server.module.order.mapper.OrderStatusLogMapper;
import com.xianguoji.server.module.order.mapper.RefundMapper;
import com.xianguoji.server.module.order.service.OrderService;
import com.xianguoji.server.module.order.vo.OrderPreviewVO;
import com.xianguoji.server.module.order.vo.OrderVO;
import com.xianguoji.server.module.order.vo.RefundVO;
import com.xianguoji.server.module.promo.entity.Coupon;
import com.xianguoji.server.module.promo.service.PromotionQuote;
import com.xianguoji.server.module.promo.entity.UserCoupon;
import com.xianguoji.server.module.promo.mapper.CouponMapper;
import com.xianguoji.server.module.promo.mapper.PromotionRuleMapper;
import com.xianguoji.server.module.promo.mapper.UserCouponMapper;
import com.xianguoji.server.module.promo.service.GroupBuyService;
import com.xianguoji.server.module.promo.service.PromoService;
import com.xianguoji.server.module.promo.service.CouponPolicy;
import com.xianguoji.server.common.event.OrderPaidEvent;
import com.xianguoji.server.common.websocket.WsNotificationService;
import com.xianguoji.server.module.shop.entity.DeliverySetting;
import com.xianguoji.server.module.shop.entity.PickupPoint;
import com.xianguoji.server.module.shop.entity.Shop;
import com.xianguoji.server.module.user.entity.UserAddress;
import com.xianguoji.server.module.shop.mapper.DeliverySettingMapper;
import com.xianguoji.server.module.shop.mapper.PickupPointMapper;
import com.xianguoji.server.module.shop.mapper.ShopMapper;
import com.xianguoji.server.module.user.mapper.UserAddressMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private final com.xianguoji.server.module.catalog.service.Inventory inventory;
    private final org.springframework.jdbc.core.JdbcTemplate db;
    private final PaymentBook payments;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderStatusLogMapper statusLogMapper;
    private final RefundMapper refundMapper;
    private final CartItemMapper cartItemMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductMapper productMapper;
    private final UserAddressMapper addressMapper;
    private final PickupPointMapper pickupPointMapper;
    private final DeliverySettingMapper deliverySettingMapper;
    private final UserCouponMapper userCouponMapper;
    private final CouponMapper couponMapper;
    private final PromotionRuleMapper promotionRuleMapper;
    private final GroupBuyService groupBuyService;
    private final PromoService promoService;
    private final ShopMapper shopMapper;
    private final WsNotificationService wsNotificationService;
    private final StockRedisHelper stockRedisHelper;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public OrderPreviewVO preview(Long uid, OrderPreviewDto dto) {
        checkShopOpen();
        if (!Integer.valueOf(1).equals(dto.getDeliveryType()) && !Integer.valueOf(2).equals(dto.getDeliveryType())) {
            throw new BizException(ResultCode.PARAM_ERROR, "配送方式不正确");
        }
        List<CartItem> cartItems = checkoutItems(uid, dto, false);
        if (cartItems.isEmpty()) throw new BizException(ResultCode.BIZ_ERROR, "购物车为空");

        BigDecimal goodsAmount = BigDecimal.ZERO;
        List<OrderPreviewVO.OrderItemPreview> itemPreviews = new ArrayList<>();
        for (var line : CartLine.load(cartItems, skuMapper, productMapper)) {
            CartItem ci = line.item();
            line.requireAvailable(ci.getQuantity());
            ProductSku sku = line.sku();
            Product product = line.product();
            BigDecimal subtotal = sku.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity()));
            goodsAmount = goodsAmount.add(subtotal);
            itemPreviews.add(OrderPreviewVO.OrderItemPreview.builder()
                    .productId(product.getId())
                    .skuId(sku.getId())
                    .productName(product.getName())
                    .specName(sku.getSpecName())
                    .image(product.getMainImage())
                    .price(sku.getPrice())
                    .originalPrice(sku.getOriginalPrice())
                    .quantity(ci.getQuantity())
                    .subtotal(subtotal)
                    .build());
        }

        var promotion = PromotionQuote.load(promotionRuleMapper, goodsAmount);
        BigDecimal discountAmount = promotion.discount();
        BigDecimal couponAmount = couponAmount(uid, dto.getUserCouponId(), goodsAmount, discountAmount,
                cartItems.stream().map(CartItem::getProductId).toList());
        var setting = dto.getDeliveryType() == 1 ? deliverySettingMapper.selectById(1) : null;
        BigDecimal deliveryFee = DeliveryWindows.fee(goodsAmount, setting);
        BigDecimal payAmount = goodsAmount.subtract(discountAmount).subtract(couponAmount).add(deliveryFee).max(BigDecimal.ZERO);

        OrderPreviewVO.AddressVO addressVO = null;
        OrderPreviewVO.PickupPointVO pickupVO = null;
        if (dto.getDeliveryType() == 1) {
            UserAddress addr = null;
            if (dto.getAddressId() != null) {
                addr = ownedAddress(uid, dto.getAddressId());
            }
            // Auto-load default address if no addressId provided
            if (addr == null) {
                addr = addressMapper.selectOne(new LambdaQueryWrapper<UserAddress>()
                        .eq(UserAddress::getUserId, uid)
                        .eq(UserAddress::getIsDefault, 1)
                        .last("LIMIT 1"));
            }
            // Fallback to any address if no default
            if (addr == null) {
                addr = addressMapper.selectOne(new LambdaQueryWrapper<UserAddress>()
                        .eq(UserAddress::getUserId, uid)
                        .last("LIMIT 1"));
            }
            if (addr != null) addressVO = OrderPreviewVO.AddressVO.builder()
                    .id(addr.getId()).consignee(addr.getConsignee()).phone(addr.getPhone())
                    .fullAddress(addr.getProvince() + addr.getCity() + addr.getDistrict() + addr.getDetail()).build();
        }
        if (dto.getDeliveryType() == 2 && dto.getPickupPointId() != null) {
            PickupPoint pp = activePickupPoint(dto.getPickupPointId());
            pickupVO = OrderPreviewVO.PickupPointVO.builder()
                    .id(pp.getId()).name(pp.getName()).address(pp.getAddress()).build();
        }

        return OrderPreviewVO.builder()
                .items(itemPreviews)
                .goodsAmount(goodsAmount)
                .discountAmount(discountAmount)
                .couponAmount(couponAmount)
                .deliveryFee(deliveryFee)
                .payAmount(payAmount)
                .promotionTip(promotion.next())
                .minOrderAmount(DeliveryWindows.minimum(setting))
                .address(addressVO)
                .pickupPoint(pickupVO)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @com.xianguoji.server.common.annotation.Idempotent(key = "order:submit", ttl = 5, message = "请勿重复提交订单")
    public String submit(Long uid, OrderSubmitDto dto) {
        if (dto.getDirectBuy() != null && dto.getExpectedAmount() == null)
            throw new BizException(ResultCode.PARAM_ERROR, "请先确认结算金额");
        checkShopOpen();
        if (!Integer.valueOf(1).equals(dto.getDeliveryType()) && !Integer.valueOf(2).equals(dto.getDeliveryType())) {
            throw new BizException(ResultCode.PARAM_ERROR, "配送方式不正确");
        }
        // Validate: delivery requires address, pickup requires pickup point
        if (dto.getDeliveryType() == 1 && dto.getAddressId() == null) {
            throw new BizException(ResultCode.BIZ_ERROR, "请选择收货地址");
        }
        if (dto.getDeliveryType() == 2 && dto.getPickupPointId() == null) {
            throw new BizException(ResultCode.BIZ_ERROR, "请选择自提点");
        }
        UserAddress addr = dto.getDeliveryType() == 1 ? ownedAddress(uid, dto.getAddressId()) : null;
        if (dto.getDeliveryType() == 2) activePickupPoint(dto.getPickupPointId());
        DeliverySetting setting = addr == null ? null : deliverySettingMapper.selectById(1);
        String deliveryTime = addr == null ? null : DeliveryWindows.validate(setting, addr, dto.getDeliveryTime());
        List<CartItem> cartItems = checkoutItems(uid, dto, true);
        if (cartItems.isEmpty()) throw new BizException(ResultCode.BIZ_ERROR, "购物车为空");

        // 1. 锁库存 + 计算商品总价
        BigDecimal goodsAmount = BigDecimal.ZERO;
        List<OrderItem> orderItems = new ArrayList<>();
        for (var line : CartLine.load(cartItems, skuMapper, productMapper)) {
            CartItem ci = line.item();
            line.requireAvailable(ci.getQuantity());
            ProductSku sku = line.sku();
            Product product = line.product();
            if (!stockRedisHelper.reserve(ci.getSkuId(), ci.getQuantity())) {
                throw new BizException(ResultCode.STOCK_NOT_ENOUGH, product.getName() + " 库存不足");
            }
            // DB 乐观锁兜底
            int rows = skuMapper.update(null, new LambdaUpdateWrapper<ProductSku>()
                    .eq(ProductSku::getId, ci.getSkuId())
                    .ge(ProductSku::getStock, ci.getQuantity())
                    .setSql("stock = stock - " + ci.getQuantity() + ", sales = sales + " + ci.getQuantity()));
            if (rows == 0) {
                throw new BizException(ResultCode.STOCK_NOT_ENOUGH, product.getName() + " 库存不足");
            }

            BigDecimal subtotal = sku.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity()));
            goodsAmount = goodsAmount.add(subtotal);

            OrderItem oi = new OrderItem();
            oi.setProductId(product.getId());
            oi.setSkuId(sku.getId());
            oi.setProductName(product.getName());
            oi.setSpecName(sku.getSpecName());
            oi.setImage(product.getMainImage());
            oi.setPrice(sku.getPrice());
            oi.setOriginalPrice(sku.getOriginalPrice());
            oi.setQuantity(ci.getQuantity());
            oi.setSubtotal(subtotal);
            oi.setIsReviewed(0);
            orderItems.add(oi);
        }

        // 2. 计算金额
        BigDecimal discountAmount = promoService.calculateDiscount(goodsAmount).min(goodsAmount);
        BigDecimal couponAmount = couponAmount(uid, dto.getUserCouponId(), goodsAmount, discountAmount,
                cartItems.stream().map(CartItem::getProductId).toList());
        BigDecimal deliveryFee = BigDecimal.ZERO;
        if (dto.getDeliveryType() == 1) {
            DeliveryWindows.requireMinimum(goodsAmount, setting);
            deliveryFee = DeliveryWindows.fee(goodsAmount, setting);
        }
        BigDecimal payAmount = goodsAmount.subtract(discountAmount).subtract(couponAmount).add(deliveryFee);
        if (payAmount.compareTo(BigDecimal.ZERO) < 0) payAmount = BigDecimal.ZERO;

        if (dto.getExpectedAmount() != null && payAmount.compareTo(dto.getExpectedAmount()) != 0) {
            throw new BizException(ResultCode.CONFLICT, "结算金额已变化，请重新确认");
        }

        // 3. 生成订单
        String orderNo = OrderNoUtil.gen();
        Order order = new Order();
        order.setOrderNo(orderNo);
        order.setUserId(uid);
        order.setStatus(OrderStatus.PENDING_PAY.getCode());
        order.setPayStatus(0);
        order.setDeliveryType(dto.getDeliveryType());
        order.setDeliveryTime(deliveryTime);
        order.setGoodsAmount(goodsAmount);
        order.setCouponAmount(couponAmount);
        order.setDiscountAmount(discountAmount);
        order.setDeliveryFee(deliveryFee);
        order.setPayAmount(payAmount);
        order.setUserCouponId(dto.getUserCouponId());
        // The channel is assigned by checkout, never by the order payload.
        order.setUserRemark(dto.getUserRemark());

        if (addr != null) {
            order.setAddressId(addr.getId());
            order.setConsignee(addr.getConsignee());
            order.setConsigneePhone(addr.getPhone());
            order.setConsigneeAddress(addr.getProvince() + addr.getCity() + addr.getDistrict() + addr.getDetail());
        }
        if (dto.getDeliveryType() == 2) {
            order.setPickupPointId(dto.getPickupPointId());
            order.setPickupCode(PickupCodeUtil.gen());
        }

        orderMapper.insert(order);

        // 4. 写订单项
        for (OrderItem oi : orderItems) {
            oi.setOrderId(order.getId());
            orderItemMapper.insert(oi);
            inventory.record(oi.getSkuId(),-oi.getQuantity(),"order");
        }

        // 5. 状态日志
        addStatusLog(order.getId(), null, OrderStatus.PENDING_PAY.getCode(), 1, uid, "提交订单，等待支付");

        // 占用优惠券与创建订单在同一事务中，条件更新防止重复核销。
        if (dto.getUserCouponId() != null) {
            int used = userCouponMapper.update(null, new LambdaUpdateWrapper<UserCoupon>()
                    .eq(UserCoupon::getId, dto.getUserCouponId())
                    .eq(UserCoupon::getUserId, uid)
                    .eq(UserCoupon::getStatus, 0)
                    .gt(UserCoupon::getExpireAt, LocalDateTime.now())
                    .set(UserCoupon::getStatus, 1)
                    .set(UserCoupon::getOrderId, order.getId())
                    .set(UserCoupon::getUsedAt, LocalDateTime.now()));
            if (used != 1) throw new BizException(ResultCode.COUPON_NOT_AVAILABLE);
        }

        // 7. 清理购物车
        if (dto.getDirectBuy() == null) {
            cartItemMapper.deleteBatchIds(cartItems.stream().map(CartItem::getId).toList());
        }

        // 8. 同步商品冗余字段（按 productId 去重，避免一单多 SKU 同商品时重复刷）
        cartItems.stream()
                .map(CartItem::getProductId)
                .distinct()
                .forEach(productId -> {
                    afterCommit(() -> notifyIfStockWarn(productId));
                });

        return orderNo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Order preparePayment(Long uid,String no,String method) {
        Order order=getOrderForUpdate(no);
        if(!order.getUserId().equals(uid)) throw new BizException(ResultCode.ACCESS_DENIED);
        if(order.getPayStatus()==1 && order.getStatus()!=7) return order;
        if("OFFLINE".equals(method) && method.equals(order.getPayMethod()) && order.getStatus()>=1
                && order.getStatus()<=4 && order.getPayStatus()==0) return order;
        if(order.getStatus()!=0 || order.getPayStatus()!=0)
            throw new BizException(ResultCode.ORDER_STATUS_INVALID);
        if(!order.getCreatedAt().plusMinutes(15).isAfter(LocalDateTime.now()))
            throw PaymentBook.invalid("付款时间已过，请重新下单");
        if(order.getGroupBuyInstanceId()!=null) {
            if(db.queryForObject("SELECT COUNT(*) FROM group_buy_instance WHERE id=? AND status=1 AND expire_at>?",Integer.class,
                    order.getGroupBuyInstanceId(),LocalDateTime.now())!=1)
                throw PaymentBook.invalid("拼团已结束");
        }
        var e=payments.begin(order,method);
        if ("OFFLINE".equals(method)) {
            order.setStatus(1);
            order.setPayMethod(method);
            orderMapper.updateById(order);
            addStatusLog(order.getId(),0,1,1,uid,"线下付款，等待商家收款");
            afterCommit(()->wsNotificationService.notifyNewOrder(no,order.getPayAmount().toPlainString(),"线下待收款"));
        } else if ("ZERO".equals(method)) {
            settlePayment(no,new PaymentChannel.Result(e.ref(),0,"","PAID","Z"+e.ref()),null);
        }
        return order;
    }

    @Override
    @Transactional(rollbackFor=Exception.class)
    public void settlePayment(String no,PaymentChannel.Result result,Long staff) {
        Order order=getOrderForUpdate(no);
        var e=payments.find(no);
        PaymentBook.verify(e,result);
        if ("PAID".equals(e.state()) && java.util.Objects.equals(e.trade(),result.trade())) return;
        boolean offline="OFFLINE".equals(e.channel());
        if(order.getPayStatus()!=0 || PaymentBook.cents(order.getPayAmount())!=e.cents()
            || (offline ? staff==null || !java.util.Set.of(3,4).contains(order.getStatus()) : order.getStatus()!=0))
            throw PaymentBook.invalid("请核对订单状态后再收款");
        payments.record(e,result,staff);
        int before=order.getStatus();
        if(!offline) order.setStatus(1);
        order.setPayStatus(1);
        order.setPayMethod(e.channel());
        order.setPayTradeNo(result.trade());
        order.setPayTime(LocalDateTime.now());
        orderMapper.updateById(order);
        addStatusLog(order.getId(),before,order.getStatus(),offline?2:3,staff,e.channel()+" 收款已确认");
        // A late verified receipt must remain refundable even if the group has just expired.
        if(order.getGroupBuyInstanceId()!=null && db.queryForObject(
                "SELECT COUNT(*) FROM group_buy_instance WHERE id=? AND status=1 AND expire_at>?",
                Integer.class,order.getGroupBuyInstanceId(),LocalDateTime.now())==1)
            groupBuyService.onPaid(order.getGroupBuyInstanceId());
        if(!offline) eventPublisher.publishEvent(new OrderPaidEvent(this,no,order.getId(),
                order.getPayAmount().toPlainString(),order.getDeliveryType()));
    }

    @Override
    public PageVO<OrderVO> userOrderPage(Long uid, OrderQry qry) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .eq(Order::getUserId, uid);
        applyTabFilter(wrapper, qry.getTab());
        wrapper.orderByDesc(Order::getCreatedAt);

        Page<Order> page = orderMapper.selectPage(new Page<>(qry.getPage(), qry.getSize()), wrapper);
        List<OrderVO> voList = orderList(page.getRecords());
        return new PageVO<>(page.getTotal(), voList, qry.getPage(), qry.getSize());
    }

    @Override
    public OrderVO getOrderDetail(Long uid, String orderNo) {
        Order order = getOrderByNo(orderNo);
        if (!order.getUserId().equals(uid)) throw new BizException(ResultCode.ACCESS_DENIED);
        OrderVO detail = detailWithRefund(order);
        if (order.getStatus() == OrderStatus.PENDING_PICKUP.getCode()) detail.setPickupCode(order.getPickupCode());
        return detail;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelOrder(Long uid, String orderNo) {
        Order order = getOrderForUpdate(orderNo);
        if (!order.getUserId().equals(uid)) throw new BizException(ResultCode.ACCESS_DENIED);
        if (order.getStatus() != OrderStatus.PENDING_PAY.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID, "只能取消待付款订单");
        }
        cancelUnpaid(order, 1, uid, "用户主动取消");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelExpiredOrder(String orderNo, LocalDateTime threshold) {
        Order order = getOrderForUpdate(orderNo);
        if (order.getStatus() != OrderStatus.PENDING_PAY.getCode()
                || !Integer.valueOf(0).equals(order.getPayStatus())
                || order.getCreatedAt() == null || !order.getCreatedAt().isBefore(threshold)) return;
        cancelUnpaid(order, 3, null, "超时未付款，系统自动取消");
    }

    private void cancelUnpaid(Order order, int operatorType, Long operatorId, String reason) {
        int fromStatus=order.getStatus();
        payments.close(order);
        order.setStatus(OrderStatus.CANCELLED.getCode());
        order.setCancelReason(reason);
        orderMapper.updateById(order);
        addStatusLog(order.getId(), fromStatus, OrderStatus.CANCELLED.getCode(),
                operatorType, operatorId, reason);
        releaseOrderResources(order);
        if (order.getGroupBuyInstanceId()!=null)
            groupBuyService.leave(order.getGroupBuyInstanceId(),order.getId(),order.getUserId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void confirmReceive(Long uid, String orderNo) {
        Order order = getOrderForUpdate(orderNo);
        if (!order.getUserId().equals(uid)) throw new BizException(ResultCode.ACCESS_DENIED);
        if (order.getStatus() != OrderStatus.DELIVERING.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID, "当前状态不可确认收货");
        }
        int fromStatus = order.getStatus();
        if(!Integer.valueOf(1).equals(order.getPayStatus())) throw PaymentBook.invalid("请先由商家确认收款");
        order.setStatus(OrderStatus.COMPLETED.getCode());
        order.setFinishedAt(completionTime(order));
        orderMapper.updateById(order);
        addStatusLog(order.getId(), fromStatus, OrderStatus.COMPLETED.getCode(), 1, uid, "确认收货");
        db.update("INSERT INTO delivery_record(order_id,signed_by,signed_at) VALUES(?,'buyer',?) ON DUPLICATE KEY UPDATE signed_by=VALUES(signed_by),signed_at=VALUES(signed_at)",order.getId(),order.getFinishedAt());
    }

    @Override
    public void remindShip(Long uid, String orderNo) {
        Order order = getOrderByNo(orderNo);
        if (!order.getUserId().equals(uid)) throw new BizException(ResultCode.ACCESS_DENIED);
        wsNotificationService.notifyRemindShip(orderNo);
        log.info("用户{}提醒发货，订单{}", uid, orderNo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void repurchase(Long uid, String orderNo) {
        Order order = getOrderByNo(orderNo);
        if (!order.getUserId().equals(uid)) throw new BizException(ResultCode.ACCESS_DENIED);
        List<OrderItem> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, order.getId()));
        for (OrderItem oi : items) {
            CartItem existing = cartItemMapper.selectOne(
                    new LambdaQueryWrapper<CartItem>()
                            .eq(CartItem::getUserId, uid)
                            .eq(CartItem::getSkuId, oi.getSkuId()));
            if (existing != null) {
                existing.setQuantity(existing.getQuantity() + oi.getQuantity());
                cartItemMapper.updateById(existing);
            } else {
                CartItem ci = new CartItem();
                ci.setUserId(uid);
                ci.setProductId(oi.getProductId());
                ci.setSkuId(oi.getSkuId());
                ci.setQuantity(oi.getQuantity());
                ci.setSelected(1);
                cartItemMapper.insert(ci);
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String applyRefund(Long uid, RefundApplyDto dto) {
        Order order = getOrderForUpdate(dto.getOrderNo());
        if (order.getGroupBuyInstanceId()!=null) groupBuyService.requireSuccess(order.getGroupBuyInstanceId());
        if (!order.getUserId().equals(uid)) throw new BizException(ResultCode.ACCESS_DENIED);
        if (!Integer.valueOf(1).equals(order.getPayStatus()) || !OrderStatus.isRefundableStatus(order.getStatus())) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID, "订单状态不允许退款");
        }

        Refund existing = refundMapper.selectOne(new LambdaQueryWrapper<Refund>()
                .eq(Refund::getOrderId, order.getId())
                .in(Refund::getStatus, 0, 1, 3)
                .last("LIMIT 1"));
        if (existing!=null && existing.getStatus()!=3) return existing.getRefundNo();
        if (existing!=null && (dto.getOrderItemId()==null || order.getStatus()!=5))
            throw new BizException(ResultCode.CONFLICT,"已有退款记录，请按剩余商品申请");
        if (order.getStatus()==5) {
            if (db.queryForObject("SELECT COUNT(*) FROM refund r LEFT JOIN refund_line l ON l.refund_id=r.id WHERE r.order_id=? AND r.status=3 AND l.refund_id IS NULL",
                    Integer.class,order.getId())>0)
                throw new BizException(ResultCode.CONFLICT,"历史退款缺少明细，请联系人工核对");
            if (dto.getOrderItemId()==null && db.queryForObject("SELECT COUNT(*) FROM replacement_request WHERE order_id=? AND state<>'rejected'",Integer.class,order.getId())>0)
                throw new BizException(ResultCode.CONFLICT,"已有补换货，请按剩余商品申请");
        }

        int fromStatus = order.getStatus();
        Refund refund = new Refund();
        refund.setRefundNo(OrderNoUtil.genRefundNo());
        refund.setOrderId(order.getId());
        refund.setUserId(uid);
        refund.setType(dto.getType());
        refund.setAmount(order.getPayAmount());
        refund.setReason(dto.getReason());
        if (dto.getOrderItemId()!=null || dto.getQuantity()!=null) {
            OrderItem item=dto.getOrderItemId()==null ? null : orderItemMapper.selectById(dto.getOrderItemId());
            refund.setAmount(com.xianguoji.server.module.order.service.RefundPricing.partial(order,item,dto.getQuantity()));
            if (used(item.getId())+dto.getQuantity()>item.getQuantity())
                throw new BizException(ResultCode.CONFLICT,"超出可售后数量");
            String label=item.getProductName()+" "+item.getSpecName();
            refund.setReason(label.substring(0,Math.min(72,label.length()))+" ×"+dto.getQuantity()+" · "+
                    java.util.Objects.toString(dto.getReason(),"商品问题"));
        }
        refund.setImages(dto.getImages());
        refund.setStatus(0);
        refundMapper.insert(refund);
        if (dto.getOrderItemId()!=null)
            db.update("INSERT INTO refund_line(refund_id,item_id,quantity) VALUES(?,?,?)",refund.getId(),dto.getOrderItemId(),dto.getQuantity());

        order.setStatus(OrderStatus.REFUNDING.getCode());
        orderMapper.updateById(order);
        addStatusLog(order.getId(), fromStatus, OrderStatus.REFUNDING.getCode(), 1, uid, "申请退款");

        // WebSocket通知商家端
        afterCommit(() -> wsNotificationService.notifyRefundApply(order.getOrderNo(), refund.getAmount().toPlainString()));
        return refund.getRefundNo();
    }

    @Override
    public RefundVO getRefundDetail(Long uid, String refundNo) {
        Refund refund = refundMapper.selectOne(
                new LambdaQueryWrapper<Refund>().eq(Refund::getRefundNo, refundNo));
        if (refund == null || !refund.getUserId().equals(uid)) throw new BizException(ResultCode.NOT_FOUND);
        Order order = orderMapper.selectById(refund.getOrderId());
        return RefundVO.builder()
                .id(refund.getId())
                .refundNo(refund.getRefundNo())
                .orderNo(order != null ? order.getOrderNo() : "")
                .type(refund.getType())
                .amount(refund.getAmount())
                .reason(refund.getReason())
                .images(refund.getImages())
                .status(refund.getStatus())
                .refundChannel(refund.getRefundChannel())
                .refundTransactionId(refund.getRefundTransactionId())
                .rejectReason(refund.getRejectReason())
                .handledAt(refund.getHandledAt())
                .createdAt(refund.getCreatedAt())
                .build();
    }

    // ===== 商家端 =====

    @Override
    public PageVO<OrderVO> adminOrderPage(AdminOrderQry qry) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        if (qry.getStatus() != null) wrapper.eq(Order::getStatus, qry.getStatus());
        if (qry.getKeyword() != null && !qry.getKeyword().isBlank()) {
            wrapper.and(w -> w.like(Order::getOrderNo, qry.getKeyword())
                    .or().like(Order::getConsignee, qry.getKeyword())
                    .or().like(Order::getConsigneePhone, qry.getKeyword().trim()));
        }
        if (qry.getStartDate() != null) {
            wrapper.ge(Order::getCreatedAt, qry.getStartDate() + " 00:00:00");
        }
        if (qry.getEndDate() != null) {
            wrapper.le(Order::getCreatedAt, qry.getEndDate() + " 23:59:59");
        }
        wrapper.orderByDesc(Order::getCreatedAt);

        Page<Order> page = orderMapper.selectPage(new Page<>(qry.getPage(), qry.getSize()), wrapper);
        List<OrderVO> voList = orderList(page.getRecords());
        return new PageVO<>(page.getTotal(), voList, qry.getPage(), qry.getSize());
    }

    @Override
    public OrderVO adminOrderDetail(String orderNo) {
        Order order = getOrderByNo(orderNo);
        return detailWithRefund(order);
    }

    private OrderVO detailWithRefund(Order order) {
        OrderVO detail = toOrderVO(order);
        detail.setDelivery(db.queryForList("SELECT eta,proof,signed_by signedBy,signed_at signedAt FROM delivery_record WHERE order_id=?",order.getId()).stream().findFirst().orElse(null));
        detail.setReplacements(db.queryForList("SELECT id,kind,quantity,state,reason,reply FROM replacement_request WHERE order_id=? ORDER BY id DESC",order.getId()));
        detail.setAfterSales(db.queryForList("SELECT refund_no refundNo,amount,status,reason,reject_reason rejectReason FROM refund WHERE order_id=? ORDER BY id DESC",order.getId()));
        if (order.getStatus()==5) for (var item:detail.getItems())
            item.setAvailableQuantity(Math.max(0,item.getQuantity()-used(item.getId())));
        if (order.getPickupPointId() != null) {
            PickupPoint point = pickupPointMapper.selectById(order.getPickupPointId());
            if (point != null) detail.setPickupPoint(OrderPreviewVO.PickupPointVO.builder()
                    .id(point.getId()).name(point.getName()).address(point.getAddress()).build());
        }
        detail.setUpdates(statusLogMapper.selectList(new LambdaQueryWrapper<OrderStatusLog>()
                        .eq(OrderStatusLog::getOrderId, order.getId())
                        .in(OrderStatusLog::getToStatus, 3, 4)
                        .apply("from_status = to_status")
                        .orderByDesc(OrderStatusLog::getId).last("LIMIT 20"))
                .stream().map(row -> new OrderVO.Update(row.getRemark(), row.getCreatedAt(),
                        row.getOperatorType() == 1)).toList());
        if (order.getPayStatus() != null && order.getPayStatus() != 0) {
            Refund pending = refundMapper.selectOne(new LambdaQueryWrapper<Refund>()
                    .eq(Refund::getOrderId, order.getId())
                    .orderByDesc(Refund::getId).last("LIMIT 1"));
            if (pending != null) {
                detail.setRefundNo(pending.getRefundNo());
                detail.setRefundReason(pending.getReason());
                detail.setRefundAmount(pending.getAmount());
                detail.setRefundImages(pending.getImages());
                detail.setRefundStatus(pending.getStatus());
                detail.setRejectReason(pending.getRejectReason());
            }
        }
        return detail;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void acceptOrder(String orderNo) {
        Order order = getOrderForUpdate(orderNo);
        if (order.getGroupBuyInstanceId()!=null) groupBuyService.requireSuccess(order.getGroupBuyInstanceId());
        if (order.getStatus() != OrderStatus.PENDING_ACCEPT.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID, "只能接单待接单状态订单");
        }
        order.setStatus(OrderStatus.PREPARING.getCode());
        orderMapper.updateById(order);
        addStatusLog(order.getId(), OrderStatus.PENDING_ACCEPT.getCode(), OrderStatus.PREPARING.getCode(), 2, null, "商家接单");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void rejectOrder(String orderNo, String reason) {
        Order order = getOrderForUpdate(orderNo);
        if (order.getGroupBuyInstanceId()!=null) groupBuyService.requireSuccess(order.getGroupBuyInstanceId());
        if (order.getStatus() != OrderStatus.PENDING_ACCEPT.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID);
        }
        if (order.getPayStatus()==0 && "OFFLINE".equals(order.getPayMethod())) {
            cancelUnpaid(order,2,LoginContext.sid(),"商家拒绝线下订单："+reason);
            return;
        }
        if (!Integer.valueOf(1).equals(order.getPayStatus())) throw new BizException(ResultCode.ORDER_STATUS_INVALID);
        Refund refund = new Refund();
        refund.setRefundNo(OrderNoUtil.genRefundNo());
        refund.setOrderId(order.getId());
        refund.setUserId(order.getUserId());
        refund.setType(1);
        refund.setAmount(order.getPayAmount());
        refund.setReason("商家拒单: " + reason);
        payments.enqueue(order,refund,LoginContext.sid());
        refundMapper.insert(refund);
        order.setStatus(7);
        order.setCancelReason(reason);
        orderMapper.updateById(order);
        addStatusLog(order.getId(),1,7,2,LoginContext.sid(),"商家拒单，等待退款");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void shipOrder(String orderNo, Integer deliveryType, String courierName, String courierPhone) {
        Order order = getOrderForUpdate(orderNo);
        if (order.getGroupBuyInstanceId()!=null) groupBuyService.requireSuccess(order.getGroupBuyInstanceId());
        if (order.getStatus() != OrderStatus.PREPARING.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID);
        }
        int toStatus = Integer.valueOf(2).equals(order.getDeliveryType())
                ? OrderStatus.PENDING_PICKUP.getCode()
                : OrderStatus.DELIVERING.getCode();
        order.setStatus(toStatus);
        if(courierName!=null) order.setCourierName(courierName);
        if(courierPhone!=null) order.setCourierPhone(courierPhone);
        order.setDeliveredAt(LocalDateTime.now().withNano(0));
        orderMapper.updateById(order);
        addStatusLog(order.getId(), OrderStatus.PREPARING.getCode(), toStatus, 2, null, "标记出库");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void pickupVerify(String orderNo, String pickupCode) {
        Order order = getOrderForUpdate(orderNo);
        if (order.getStatus() != OrderStatus.PENDING_PICKUP.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID);
        }
        if (pickupCode == null || pickupCode.isBlank() || !pickupCode.strip().equals(order.getPickupCode())) {
            throw new BizException(ResultCode.BIZ_ERROR, "自提码不正确");
        }
        if(!Integer.valueOf(1).equals(order.getPayStatus())) throw PaymentBook.invalid("请先由商家确认收款");
        order.setStatus(OrderStatus.COMPLETED.getCode());
        order.setFinishedAt(completionTime(order));
        orderMapper.updateById(order);
        addStatusLog(order.getId(), OrderStatus.PENDING_PICKUP.getCode(), OrderStatus.COMPLETED.getCode(), 2, null, "核销自提码");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void completeOrder(String orderNo) {
        Order order = getOrderForUpdate(orderNo);
        if (order.getStatus() != OrderStatus.DELIVERING.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID, "只能完成配送中的订单");
        }
        int fromStatus = order.getStatus();
        if(!Integer.valueOf(1).equals(order.getPayStatus())) throw PaymentBook.invalid("请先由商家确认收款");
        order.setStatus(OrderStatus.COMPLETED.getCode());
        order.setFinishedAt(completionTime(order));
        orderMapper.updateById(order);
        addStatusLog(order.getId(), fromStatus, OrderStatus.COMPLETED.getCode(), 2, null, "商家确认送达");
        db.update("INSERT INTO delivery_record(order_id,signed_by,signed_at) VALUES(?,'merchant',?) ON DUPLICATE KEY UPDATE signed_by=VALUES(signed_by),signed_at=VALUES(signed_at)",order.getId(),order.getFinishedAt());
    }

    @Override
    public Object printReceipt(String orderNo) {
        Order order = getOrderByNo(orderNo);
        List<OrderItem> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, order.getId()));
        return Map.of("orderNo", orderNo, "items", items, "payAmount", order.getPayAmount(),
                "createdAt", order.getCreatedAt());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void approveRefund(String refundNo) {
        Refund initial = findRefund(refundNo, false);
        Order order = lockRefundOrder(initial);
        Refund refund = findRefund(refundNo, true);
        if (refund.getStatus() == 3) return;
        if ((refund.getStatus() != 0 && refund.getStatus() != 1)
                || order.getStatus() != OrderStatus.REFUNDING.getCode()
                || !Integer.valueOf(1).equals(order.getPayStatus())) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID, "退款单状态不正确");
        }
        if(refund.getStatus()==1) return;
        int from=refundOriginalStatus(order.getId());
        if (refund.getAmount().compareTo(order.getPayAmount())<0 && from!=5)
            throw PaymentBook.invalid("仅已完成的订单支持部分退款");
        payments.enqueue(order,refund,LoginContext.sid());
        refundMapper.updateById(refund);
    }

    @Override
    @Transactional(rollbackFor=Exception.class)
    public void finishRefund(PaymentChannel.Result result) {
        Refund initial=findRefund(result.ref(),false);
        Order order=lockRefundOrder(initial);
        Refund refund=findRefund(result.ref(),true);
        if(refund.getStatus()==3) {
            var original=payments.find(order.getOrderNo());
            if (original==null || !original.ref().equals(result.parent()) || !result.paid()
                    || PaymentBook.cents(refund.getAmount())!=result.cents()
                    || !java.util.Objects.equals(refund.getRefundTransactionId(),result.trade()))
                throw PaymentBook.invalid("退款回执与原记录不符");
            return;
        }
        if(refund.getStatus()!=1 || order.getStatus()!=7 || order.getPayStatus()!=1)
            throw PaymentBook.invalid("退款状态已变化");
        int originalStatus=refundOriginalStatus(order.getId());
        payments.finish(order,refund,result);
        refundMapper.updateById(refund);
        BigDecimal total=db.queryForObject(
                "SELECT COALESCE(SUM(amount),0) FROM refund WHERE order_id=? AND status=3",BigDecimal.class,order.getId());
        if (total.compareTo(order.getPayAmount())>0) throw new BizException(ResultCode.CONFLICT,"累计退款超出实付");
        if (total.compareTo(order.getPayAmount()) < 0) {
            if (originalStatus != OrderStatus.COMPLETED.getCode()) throw new BizException(ResultCode.ORDER_STATUS_INVALID);
            order.setStatus(originalStatus);
            orderMapper.updateById(order);
            addStatusLog(order.getId(), OrderStatus.REFUNDING.getCode(), originalStatus,
                    3, refund.getHandledBy(), "部分退款已确认 "+refund.getAmount());
            return;
        }
        order.setPayStatus(2);
        order.setStatus(OrderStatus.REFUNDED.getCode());
        orderMapper.updateById(order);
        addStatusLog(order.getId(), OrderStatus.REFUNDING.getCode(), OrderStatus.REFUNDED.getCode(),
                3, refund.getHandledBy(), "退款已确认");
        // 未出库退款可自动归还库存；已出库生鲜的退货入库需另行验收。
        if (originalStatus == OrderStatus.PENDING_ACCEPT.getCode()
                || originalStatus == OrderStatus.PREPARING.getCode()) {
            releaseOrderResources(order);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void rejectRefund(String refundNo, String reason) {
        Refund initial = findRefund(refundNo, false);
        Order order = lockRefundOrder(initial);
        Refund refund = findRefund(refundNo, true);
        if (refund.getStatus() != 0 || order.getStatus() != OrderStatus.REFUNDING.getCode()) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID);
        }
        int restoreStatus = refundOriginalStatus(order.getId());
        refund.setStatus(2);
        refund.setRejectReason(reason);
        refund.setHandledBy(LoginContext.sid());
        refund.setHandledAt(LocalDateTime.now());
        refundMapper.updateById(refund);
        order.setStatus(restoreStatus);
        orderMapper.updateById(order);
        addStatusLog(order.getId(), OrderStatus.REFUNDING.getCode(), restoreStatus, 2,
                LoginContext.sid(), "商家拒绝退款: " + reason);
    }

    @Override
    public int newOrderCount(long since) {
        return Math.toIntExact(orderMapper.selectCount(
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getStatus, OrderStatus.PENDING_ACCEPT.getCode())
                        .gt(Order::getCreatedAt, new java.sql.Timestamp(since).toLocalDateTime())));
    }

    // ===== 私有方法 =====

    private void checkShopOpen() {
        Shop shop = shopMapper.selectOne(new LambdaQueryWrapper<Shop>().last("LIMIT 1"));
        if (shop == null || shop.getIsOpen() == null || shop.getIsOpen() != 1) {
            throw new BizException(ResultCode.SHOP_CLOSED);
        }
    }

    private Order getOrderForUpdate(String orderNo) {
        // 与到期任务保持一致，先锁团再锁订单。
        groupBuyService.lockForOrder(orderNo);
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getOrderNo, orderNo).last("FOR UPDATE"));
        if (order == null) throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        return order;
    }

    private Refund findRefund(String refundNo, boolean lock) {
        LambdaQueryWrapper<Refund> query = new LambdaQueryWrapper<Refund>().eq(Refund::getRefundNo, refundNo);
        if (lock) query.last("FOR UPDATE");
        Refund refund = refundMapper.selectOne(query);
        if (refund == null) throw new BizException(ResultCode.NOT_FOUND, "退款单不存在");
        return refund;
    }

    private Order lockRefundOrder(Refund refund) {
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getId, refund.getOrderId()).last("FOR UPDATE"));
        if (order == null) throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        return order;
    }

    private int refundOriginalStatus(Long orderId) {
        OrderStatusLog applyLog = statusLogMapper.selectOne(new LambdaQueryWrapper<OrderStatusLog>()
                .eq(OrderStatusLog::getOrderId, orderId)
                .eq(OrderStatusLog::getToStatus, OrderStatus.REFUNDING.getCode())
                .orderByDesc(OrderStatusLog::getId).last("LIMIT 1"));
        if (applyLog == null || applyLog.getFromStatus() == null) {
            throw new BizException(ResultCode.ORDER_STATUS_INVALID, "缺少退款前订单状态，请核对订单日志");
        }
        return applyLog.getFromStatus();
    }

    private void releaseOrderResources(Order order) {
        releaseStock(order.getId());
        if (order.getUserCouponId() != null) {
            userCouponMapper.update(null, new LambdaUpdateWrapper<UserCoupon>()
                    .eq(UserCoupon::getId, order.getUserCouponId())
                    .eq(UserCoupon::getUserId, order.getUserId())
                    .eq(UserCoupon::getOrderId, order.getId())
                    .eq(UserCoupon::getStatus, 1)
                    .setSql("status = CASE WHEN expire_at <= CURRENT_TIMESTAMP THEN 2 ELSE 0 END")
                    .set(UserCoupon::getOrderId, null)
                    .set(UserCoupon::getUsedAt, null));
        }
    }

    private BigDecimal couponAmount(Long uid, Long userCouponId, BigDecimal goodsAmount,
                                    BigDecimal discountAmount, List<Long> productIds) {
        if (userCouponId == null) return BigDecimal.ZERO;
        UserCoupon uc = userCouponMapper.selectById(userCouponId);
        LocalDateTime now = LocalDateTime.now();
        if (uc == null || !uid.equals(uc.getUserId()) || !Integer.valueOf(0).equals(uc.getStatus())
                || uc.getExpireAt() == null || !uc.getExpireAt().isAfter(now)) {
            throw new BizException(ResultCode.COUPON_NOT_AVAILABLE);
        }
        Coupon coupon = couponMapper.selectById(uc.getCouponId());
        String reason = CouponPolicy.unavailableReason(coupon, now, goodsAmount, productIds);
        if (reason != null) throw new BizException(ResultCode.COUPON_NOT_AVAILABLE, reason);
        return CouponPolicy.discount(coupon, goodsAmount.subtract(discountAmount));
    }

    private UserAddress ownedAddress(Long uid, Long addressId) {
        UserAddress address = addressMapper.selectById(addressId);
        if (address == null || !uid.equals(address.getUserId())) {
            throw new BizException(ResultCode.NOT_FOUND, "收货地址不存在");
        }
        return address;
    }

    private PickupPoint activePickupPoint(Long id) {
        PickupPoint point = pickupPointMapper.selectById(id);
        if (point == null || !Integer.valueOf(1).equals(point.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "自提点不可用");
        }
        return point;
    }

    private void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    action.run();
                } catch (RuntimeException ex) {
                    log.error("订单提交后通知失败", ex);
                }
            }
        });
    }

    private Order getOrderByNo(String orderNo) {
        Order order = orderMapper.selectOne(
                new LambdaQueryWrapper<Order>().eq(Order::getOrderNo, orderNo));
        if (order == null) throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        return order;
    }

    // 直接购买只构造本次结算的明细，不读取或写入购物袋。
    private List<CartItem> checkoutItems(Long uid, OrderPreviewDto dto, boolean lock) {
        var direct = dto.getDirectBuy();
        List<Long> cartItemIds = dto.getCartItemIds();
        if (direct != null) {
            if (cartItemIds != null || direct.getSkuId() == null || direct.getQuantity() == null
                    || direct.getQuantity() < 1 || direct.getQuantity() > 9999)
                throw new BizException(ResultCode.PARAM_ERROR, "请检查购买规格和数量");
            ProductSku sku = skuMapper.selectById(direct.getSkuId());
            if (sku == null || !Integer.valueOf(1).equals(sku.getStatus()))
                throw new BizException(ResultCode.PRODUCT_OFF_SHELF);
            if (sku.getStock() < direct.getQuantity()) throw new BizException(ResultCode.STOCK_NOT_ENOUGH);
            CartItem line = new CartItem();
            line.setUserId(uid);
            line.setProductId(sku.getProductId());
            line.setSkuId(sku.getId());
            line.setQuantity(direct.getQuantity());
            return List.of(line);
        }
        LambdaQueryWrapper<CartItem> wrapper = new LambdaQueryWrapper<CartItem>()
                .eq(CartItem::getUserId, uid)
                .eq(CartItem::getSelected, 1);
        if (cartItemIds != null && !cartItemIds.isEmpty()) {
            wrapper.in(CartItem::getId, cartItemIds);
        }
        if (lock) wrapper.orderByAsc(CartItem::getSkuId).last("FOR UPDATE");
        List<CartItem> rows = cartItemMapper.selectList(wrapper);
        if (cartItemIds != null && (cartItemIds.isEmpty() || rows.size() != cartItemIds.size()))
            throw new BizException(ResultCode.CONFLICT, "购物袋已变化，请重新选择商品");
        return rows;
    }

    private LocalDateTime completionTime(Order order) {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        return order.getDeliveredAt()!=null && now.isBefore(order.getDeliveredAt()) ? order.getDeliveredAt() : now;
    }

    private int used(Long item) {
        return com.xianguoji.server.module.buyer.ReplacementController.used(db,item);
    }

    private void addStatusLog(Long orderId, Integer fromStatus, Integer toStatus, int operatorType, Long operatorId, String remark) {
        OrderStatusLog log = new OrderStatusLog();
        log.setOrderId(orderId);
        log.setFromStatus(fromStatus);
        log.setToStatus(toStatus);
        log.setOperatorType(operatorType);
        log.setOperatorId(operatorId);
        log.setRemark(remark);
        statusLogMapper.insert(log);
        String title = switch (toStatus) {
            case 3 -> "订单配送中";
            case 4 -> "商品待自提";
            case 5 -> "订单已完成";
            case 7 -> "售后申请已提交";
            case 8 -> "订单已退款";
            default -> null;
        };
        if (fromStatus != null && fromStatus == 7) title = "售后处理结果";
        if (title != null) statusLogMapper.notifyBuyer(orderId, title, remark);
    }

    private void releaseStock(Long orderId) {
        List<OrderItem> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, orderId));
        for (OrderItem oi : items) {
            skuMapper.update(null, new LambdaUpdateWrapper<ProductSku>()
                    .eq(ProductSku::getId, oi.getSkuId())
                    .setSql("stock = stock + " + oi.getQuantity() + ", sales = GREATEST(sales - " + oi.getQuantity() + ", 0)"));
            stockRedisHelper.restoreAfterCommit(oi.getSkuId(), oi.getQuantity());
            inventory.record(oi.getSkuId(),oi.getQuantity(),"release");
        }
    }

    private void notifyIfStockWarn(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null || product.getStatus() == null || product.getStatus() != 1) return;
        if (product.getTotalStock() == null || product.getStockWarnThreshold() == null) return;
        if (product.getTotalStock() <= product.getStockWarnThreshold()) {
            wsNotificationService.notifyStockWarn(product.getId(), product.getName(), product.getTotalStock(), product.getStockWarnThreshold());
        }
    }

    private void applyTabFilter(LambdaQueryWrapper<Order> wrapper, String tab) {
        if (tab == null) return;
        switch (tab) {
            case "pending" -> wrapper.eq(Order::getStatus,0).eq(Order::getPayStatus,0);
            case "processing" -> wrapper.in(Order::getStatus,1,2)
                    .apply("(group_buy_instance_id IS NULL OR group_buy_instance_id IN (SELECT id FROM group_buy_instance WHERE status=2))");
            case "groupbuy" -> wrapper.isNotNull(Order::getGroupBuyInstanceId);
            case "grouping" -> wrapper.in(Order::getStatus,0,1)
                    .apply("group_buy_instance_id IN (SELECT id FROM group_buy_instance WHERE status=1)");
            case "delivering" -> wrapper.in(Order::getStatus,
                    OrderStatus.DELIVERING.getCode(), OrderStatus.PENDING_PICKUP.getCode());
            case "done" -> wrapper.eq(Order::getStatus, OrderStatus.COMPLETED.getCode());
            case "aftersale" -> wrapper.and(q->q.in(Order::getStatus,7,8)
                    .or().inSql(Order::getId,"SELECT order_id FROM refund")
                    .or().inSql(Order::getId,"SELECT order_id FROM replacement_request"));
        }
    }

    private List<OrderVO> orderList(List<Order> orders) {
        if (orders.isEmpty()) return List.of();
        var items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .in(OrderItem::getOrderId, orders.stream().map(Order::getId).toList())
                .orderByAsc(OrderItem::getId))
                .stream().collect(java.util.stream.Collectors.groupingBy(OrderItem::getOrderId));
        return orders.stream().map(o -> toOrderVO(o, items.getOrDefault(o.getId(), List.of()))).toList();
    }

    private OrderVO toOrderVO(Order order) {
        List<OrderItem> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId, order.getId()));
        return toOrderVO(order, items);
    }

    private OrderVO toOrderVO(Order order, List<OrderItem> items) {
        List<OrderVO.OrderItemVO> itemVOs = items.stream().map(oi -> OrderVO.OrderItemVO.builder()
                .id(oi.getId())
                .productId(oi.getProductId())
                .skuId(oi.getSkuId())
                .productName(oi.getProductName())
                .specName(oi.getSpecName())
                .image(oi.getImage())
                .price(oi.getPrice())
                .originalPrice(oi.getOriginalPrice())
                .quantity(oi.getQuantity())
                .subtotal(oi.getSubtotal())
                .isReviewed(oi.getIsReviewed())
                .build()).toList();

        return OrderVO.builder()
                .id(order.getId())
                .orderNo(order.getOrderNo())
                .status(order.getStatus())
                .payStatus(order.getPayStatus())
                .deliveryType(order.getDeliveryType())
                .deliveryTime(order.getDeliveryTime())
                .courierName(order.getCourierName()).courierPhone(order.getCourierPhone())
                .consignee(order.getConsignee())
                .consigneePhone(order.getConsigneePhone())
                .consigneeAddress(order.getConsigneeAddress())
                .goodsAmount(order.getGoodsAmount())
                .couponAmount(order.getCouponAmount())
                .discountAmount(order.getDiscountAmount())
                .deliveryFee(order.getDeliveryFee())
                .payAmount(order.getPayAmount())
                .payMethod(order.getPayMethod())
                .payTradeNo(order.getPayTradeNo())
                .userRemark(order.getUserRemark())
                .cancelReason(order.getCancelReason())
                .groupBuyInstanceId(order.getGroupBuyInstanceId())
                .groupBuyInstance(order.getGroupBuyInstanceId() != null ? groupBuyService.getInstanceDetail(order.getGroupBuyInstanceId()) : null)
                .payTime(order.getPayTime())
                .deliveredAt(order.getDeliveredAt())
                .finishedAt(order.getFinishedAt())
                .createdAt(order.getCreatedAt())
                .items(itemVOs)
                .build();
    }
}
