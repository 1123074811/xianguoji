package com.xianguoji.server.module.cart.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class CartSelectedDto {

    @NotNull(message = "ids不能为空")
    @jakarta.validation.constraints.Size(min=1,max=200,message="长度或数量超出上限200")
    private List<@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive Long> ids;

    @NotNull
    @jakarta.validation.constraints.Min(0)
    @jakarta.validation.constraints.Max(1)
    private Integer selected = 1;
}
