package com.xianguoji.server.module.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class WechatLoginDto {

    @NotBlank(message = "jsCode不能为空")
    @jakarta.validation.constraints.Size(max=256,message="长度或数量超出上限256")
    private String jsCode;

    @NotBlank(message = "昵称不能为空")
    @jakarta.validation.constraints.Size(max=64)
    private String nickname;

    @jakarta.validation.constraints.Size(max=255,message="长度或数量超出上限255")
    private String avatar;
}
