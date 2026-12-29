package com.xianguoji.server.module.promo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("group_buy_activity")
public class GroupBuyActivity {

    @TableId(type = IdType.AUTO)
    private Long id;
    @jakarta.validation.constraints.Positive
    private Long productId;
    @jakarta.validation.constraints.Positive
    private Long skuId;
    @jakarta.validation.constraints.Positive
    @jakarta.validation.constraints.PositiveOrZero
    @jakarta.validation.constraints.Digits(integer=8,fraction=2)
    private BigDecimal groupPrice;
    @jakarta.validation.constraints.Min(2)
    @jakarta.validation.constraints.Max(500)
    private Integer groupSize;
    @jakarta.validation.constraints.Min(1)
    @jakarta.validation.constraints.Max(8760)
    private Integer validHours;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer totalJoinCount;
    private Integer successCount;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @jakarta.validation.constraints.AssertTrue(message="结束时间必须晚于开始时间")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isValidWindow() {
        return startTime==null || endTime==null || endTime.isAfter(startTime);
    }
}
