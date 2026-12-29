package com.xianguoji.server.module.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("shop")
public class Shop {

    @TableId(type = IdType.AUTO)
    private Integer id;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String name;
    @jakarta.validation.constraints.Size(max=255,message="字段长度超出上限255")
    private String logo;
    @jakarta.validation.constraints.Size(max=255,message="字段长度超出上限255")
    private String description;
    @jakarta.validation.constraints.Size(max=20,message="字段长度超出上限20")
    private String phone;
    @jakarta.validation.constraints.Size(max=255,message="字段长度超出上限255")
    private String address;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String businessHours;
    @jakarta.validation.constraints.Min(0)
    @jakarta.validation.constraints.Max(1)
    private Integer isOpen;
    @jakarta.validation.constraints.Min(0)
    @jakarta.validation.constraints.Max(1)
    private Integer autoAccept;
    @jakarta.validation.constraints.Min(0)
    @jakarta.validation.constraints.Max(1)
    private Integer voiceNotify;
    @jakarta.validation.constraints.Size(max=32,message="字段长度超出上限32")
    private String supportPhone;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
