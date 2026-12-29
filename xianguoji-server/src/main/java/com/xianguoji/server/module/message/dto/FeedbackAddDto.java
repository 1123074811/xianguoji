package com.xianguoji.server.module.message.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class FeedbackAddDto {

    @jakarta.validation.constraints.Size(max=32)
    private String type;
    @NotBlank(message = "内容不能为空")
    @Size(max = 1000)
    private String content;
    @jakarta.validation.constraints.Size(max=9,message="长度或数量超出上限9")
    private List<@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=512) String> images;
    @jakarta.validation.constraints.Size(max=64,message="长度或数量超出上限64")
    private String contact;
}
