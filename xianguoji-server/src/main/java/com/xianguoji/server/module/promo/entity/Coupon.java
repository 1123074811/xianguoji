package com.xianguoji.server.module.promo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName(value = "coupon", autoResultMap = true)
public class Coupon {

    @TableId(type = IdType.AUTO)
    private Long id;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String name;
    private Integer type;
    @jakarta.validation.constraints.PositiveOrZero
    @jakarta.validation.constraints.Digits(integer=8,fraction=2)
    private BigDecimal amount;
    @jakarta.validation.constraints.PositiveOrZero
    @jakarta.validation.constraints.Digits(integer=8,fraction=2)
    private BigDecimal minAmount;
    private Integer total;
    private Integer receivedCount;
    private Integer usedCount;
    @jakarta.validation.constraints.Positive
    private Integer perUserLimit;
    private Integer validType;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    @jakarta.validation.constraints.Positive
    private Integer validDays;
    private Integer scope;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Integer> scopeProductIds;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @jakarta.validation.constraints.AssertTrue(message="结束时间必须晚于开始时间")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isValidWindow() {
        return startTime==null || endTime==null || endTime.isAfter(startTime);
    }
}
