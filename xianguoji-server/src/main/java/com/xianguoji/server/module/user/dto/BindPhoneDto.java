package com.xianguoji.server.module.user.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class BindPhoneDto {

    @NotBlank(message = "code不能为空")
    @jakarta.validation.constraints.Size(max=256,message="长度或数量超出上限256")
    private String code;
}
