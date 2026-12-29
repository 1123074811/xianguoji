package com.xianguoji.server.module.catalog.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("category")
public class Category {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long parentId;
    @jakarta.validation.constraints.Size(max=32,message="字段长度超出上限32")
    private String name;
    @jakarta.validation.constraints.Size(max=255,message="字段长度超出上限255")
    private String icon;
    private Integer sort;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
