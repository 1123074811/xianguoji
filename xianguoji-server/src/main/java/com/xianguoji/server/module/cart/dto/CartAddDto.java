package com.xianguoji.server.module.cart.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CartAddDto {

    @NotNull(message = "skuId不能为空")
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long skuId;

    @NotNull(message = "数量不能为空")
    @Min(value = 1, message = "数量最小1")
    @jakarta.validation.constraints.Max(value=9999,message="数量不能超过9999")
    private Integer quantity;
}
