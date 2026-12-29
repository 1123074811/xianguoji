package com.xianguoji.server.module.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AdminResetPasswordDto {

    @NotBlank(message = "账号不能为空")
    @jakarta.validation.constraints.Size(max=32)
    private String username;

    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    @NotBlank(message = "验证码不能为空")
    @jakarta.validation.constraints.Pattern(regexp="[0-9]{4,8}",message="验证码格式不正确")
    private String code;

    @NotBlank(message = "新密码不能为空")
    @Size(min = 8, max = 32, message = "密码长度需为8-32位")
    private String newPassword;
}
