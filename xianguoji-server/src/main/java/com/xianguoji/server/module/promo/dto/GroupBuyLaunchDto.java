package com.xianguoji.server.module.promo.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@lombok.EqualsAndHashCode(callSuper = true)
public class GroupBuyLaunchDto extends GroupBuyJoinDto {

    @NotNull(message = "拼团活动ID不能为空")
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long activityId;

    @jakarta.validation.constraints.Pattern(regexp="[A-Za-z0-9_-]{8,72}",message="开团请求编号无效")
    private String requestKey;
}
