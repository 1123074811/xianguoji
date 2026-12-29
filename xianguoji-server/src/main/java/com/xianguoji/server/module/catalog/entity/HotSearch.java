package com.xianguoji.server.module.catalog.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("hot_search")
public class HotSearch {

    @TableId(type = IdType.AUTO)
    private Long id;
    @jakarta.validation.constraints.Size(max=64,message="字段长度超出上限64")
    private String keyword;
    private Integer sort;
    private Integer status;
}
