package com.xianguoji.server.module.promo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("promotion_rule")
public class PromotionRule {

    @TableId(type = IdType.AUTO)
    private Long id;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String name;
    @jakarta.validation.constraints.PositiveOrZero
    @jakarta.validation.constraints.Digits(integer=8,fraction=2)
    private BigDecimal minAmount;
    @jakarta.validation.constraints.Positive
    @jakarta.validation.constraints.PositiveOrZero
    @jakarta.validation.constraints.Digits(integer=8,fraction=2)
    private BigDecimal discount;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer status;
    private LocalDateTime createdAt;

    @jakarta.validation.constraints.AssertTrue(message="结束时间必须晚于开始时间")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isValidWindow() {
        return startTime==null || endTime==null || endTime.isAfter(startTime);
    }
}
