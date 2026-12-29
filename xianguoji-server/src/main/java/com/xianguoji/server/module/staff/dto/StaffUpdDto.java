package com.xianguoji.server.module.staff.dto;

import lombok.Data;

import java.util.List;

@Data
public class StaffUpdDto {

    @jakarta.validation.constraints.Size(max=32,message="长度或数量超出上限32")
    private String name;
    @jakarta.validation.constraints.Pattern(regexp="(?:1[3-9][0-9]{9})?",message="手机号格式不正确")
    private String phone;
    @jakarta.validation.constraints.Size(max=255,message="长度或数量超出上限255")
    private String avatar;
    @jakarta.validation.constraints.Size(max=16,message="长度或数量超出上限16")
    private String role;
    @jakarta.validation.constraints.Size(max=100,message="长度或数量超出上限100")
    private List<String> permissions;
    @jakarta.validation.constraints.Min(0)
    @jakarta.validation.constraints.Max(1)
    private Integer status;
}
