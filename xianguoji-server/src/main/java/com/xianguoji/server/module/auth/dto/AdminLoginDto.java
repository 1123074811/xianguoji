package com.xianguoji.server.module.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AdminLoginDto {

    @NotBlank(message = "账号不能为空")
    @jakarta.validation.constraints.Size(max=32)
    private String username;

    @NotBlank(message = "密码不能为空")
    @jakarta.validation.constraints.Size(max=128,message="长度或数量超出上限128")
    private String password;

    @NotBlank(message = "验证码key不能为空")
    @jakarta.validation.constraints.Size(max=128,message="长度或数量超出上限128")
    private String captchaKey;

    @NotBlank(message = "验证码不能为空")
    @jakarta.validation.constraints.Size(max=12,message="长度或数量超出上限12")
    private String captchaCode;
}
