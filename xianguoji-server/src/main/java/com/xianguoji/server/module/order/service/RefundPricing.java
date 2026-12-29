package com.xianguoji.server.module.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.order.entity.Order;
import com.xianguoji.server.module.order.entity.OrderItem;

public final class RefundPricing {
    private RefundPricing() {}

    // 单次按实际商品实付比例退款，配送费不分摊，不信任客户端金额。
    public static BigDecimal partial(Order order, OrderItem item, Integer count) {
        if (!Integer.valueOf(5).equals(order.getStatus()) || item==null ||
                !order.getId().equals(item.getOrderId()) || count==null || count<1 ||
                count>item.getQuantity() || order.getGoodsAmount().signum()<=0) {
            throw new BizException(ResultCode.PARAM_ERROR,"请选择已完成订单中的商品和有效数量");
        }
        BigDecimal net=order.getPayAmount().subtract(order.getDeliveryFee());
        BigDecimal amount=item.getPrice().multiply(BigDecimal.valueOf(count)).multiply(net)
                .divide(order.getGoodsAmount(),2,RoundingMode.DOWN);
        if(amount.signum()<=0 || amount.compareTo(net)>0)
            throw new BizException(ResultCode.PARAM_ERROR,"可退款金额无效");
        return amount;
    }
}
