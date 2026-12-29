package com.xianguoji.server.module.promo.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class GroupBuyLaunchDto {

    @NotNull(message = "拼团活动ID不能为空")
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long activityId;

    @jakarta.validation.constraints.DecimalMin("0")
    @jakarta.validation.constraints.Digits(integer=8,fraction=2)
    private java.math.BigDecimal expectedAmount;
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long addressId;
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long pickupPointId;
    @jakarta.validation.constraints.Min(1)
    @jakarta.validation.constraints.Max(2)
    @jakarta.validation.constraints.NotNull(message="请选择配送方式")
    private Integer deliveryType;
    @jakarta.validation.constraints.Size(max=64,message="长度或数量超出上限64")
    private String deliveryTime;
    @jakarta.validation.constraints.Size(max=255,message="长度或数量超出上限255")
    private String userRemark;
    @jakarta.validation.constraints.Size(max=16,message="长度或数量超出上限16")
    private String payMethod;
}
