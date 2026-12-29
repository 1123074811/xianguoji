package com.xianguoji.server.module.order.dto;

import com.xianguoji.server.module.cart.dto.CartAddDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class OrderPreviewDto {
    @Valid
    private CartAddDto directBuy;

    @AssertTrue(message="直接购买与购物袋结算不能同时使用")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isSingleSource() {
        return directBuy == null || cartItemIds == null;
    }


    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long addressId;
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long pickupPointId;
    @NotNull(message = "配送方式不能为空")
    @jakarta.validation.constraints.Min(1)
    @jakarta.validation.constraints.Max(2)
    private Integer deliveryType; // 1配送 2自提
    @jakarta.validation.constraints.Size(max=64,message="长度或数量超出上限64")
    private String deliveryTime;
    @jakarta.validation.constraints.Size(max=200,message="长度或数量超出上限200")
    private List<@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive Long> cartItemIds; // null=全选
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long userCouponId;
    @jakarta.validation.constraints.Size(max=255,message="长度或数量超出上限255")
    private String userRemark;
}
