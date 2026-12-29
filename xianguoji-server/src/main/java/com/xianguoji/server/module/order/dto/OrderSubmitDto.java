package com.xianguoji.server.module.order.dto;

import lombok.EqualsAndHashCode;
import lombok.Data;


@Data
@EqualsAndHashCode(callSuper=true)
public class OrderSubmitDto extends OrderPreviewDto {

    @jakarta.validation.constraints.DecimalMin("0")
    @jakarta.validation.constraints.Digits(integer=8,fraction=2)
    private java.math.BigDecimal expectedAmount;
    @jakarta.validation.constraints.Size(max=16,message="长度或数量超出上限16")
    private String payMethod; // wechat / alipay
    private Long groupBuyActivityId; // 拼团活动ID（拼团下单时传）
    private Long groupBuyInstanceId; // 参团实例ID（参团时传）
}
