package com.xianguoji.server.module.order.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class RefundApplyDto {

    @NotNull(message = "订单号不能为空")
    @jakarta.validation.constraints.Size(max=32)
    private String orderNo;
    @NotNull(message = "退款类型不能为空")
    @jakarta.validation.constraints.Min(1)
    @jakarta.validation.constraints.Max(2)
    private Integer type; // 1仅退款 2退货退款
    @jakarta.validation.constraints.Size(max=150)
    private String reason;
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long orderItemId;
    @jakarta.validation.constraints.Max(value=9999,message="数量不能超过9999")
    private Integer quantity;
    @jakarta.validation.constraints.Size(max=5)
    private java.util.List<@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=512) String> images;
}
