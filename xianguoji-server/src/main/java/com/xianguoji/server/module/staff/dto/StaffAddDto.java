package com.xianguoji.server.module.staff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class StaffAddDto {

    @NotBlank(message = "登录账号不能为空")
    @Size(max = 32)
    private String username;

    @NotBlank(message = "密码不能为空")
    @jakarta.validation.constraints.Size(max=128,message="长度或数量超出上限128")
    private String password;

    @NotBlank(message = "姓名不能为空")
    @jakarta.validation.constraints.Size(max=32,message="长度或数量超出上限32")
    private String name;

    @jakarta.validation.constraints.Pattern(regexp="(?:1[3-9][0-9]{9})?",message="手机号格式不正确")
    private String phone;
    @jakarta.validation.constraints.Size(max=255,message="长度或数量超出上限255")
    private String avatar;
    @NotBlank(message = "角色不能为空")
    @jakarta.validation.constraints.Size(max=16,message="长度或数量超出上限16")
    private String role;
    @jakarta.validation.constraints.Size(max=100,message="长度或数量超出上限100")
    private List<String> permissions;
}
