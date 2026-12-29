package com.xianguoji.server.module.catalog.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("banner")
public class Banner {

    @TableId(type = IdType.AUTO)
    private Long id;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String title;
    @jakarta.validation.constraints.Size(max=255,message="字段长度超出上限255")
    private String image;
    private Integer linkType;
    @jakarta.validation.constraints.Size(max=255,message="字段长度超出上限255")
    private String linkValue;
    private Integer sort;
    private Integer status;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime createdAt;

    @jakarta.validation.constraints.AssertTrue(message="结束时间必须晚于开始时间")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isValidWindow() {
        return startTime==null || endTime==null || endTime.isAfter(startTime);
    }
}
