package com.xianguoji.server.module.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("pickup_point")
public class PickupPoint {

    @TableId(type = IdType.AUTO)
    private Long id;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String name;
    @jakarta.validation.constraints.Size(max=255,message="字段长度超出上限255")
    private String address;
    @jakarta.validation.constraints.Size(max=20,message="字段长度超出上限20")
    private String phone;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String businessHours;
    @jakarta.validation.constraints.DecimalMin("-180")
    @jakarta.validation.constraints.DecimalMax("180")
    private BigDecimal longitude;
    @jakarta.validation.constraints.DecimalMin("-90")
    @jakarta.validation.constraints.DecimalMax("90")
    private BigDecimal latitude;
    private Integer status;
    private Integer sort;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
