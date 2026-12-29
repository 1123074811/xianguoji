package com.xianguoji.server.module.user.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

@Data
public class UserProfileUpdDto {

    @Size(max = 64, message = "昵称最长64字")
    private String nickname;

    @jakarta.validation.constraints.Size(max=255,message="长度或数量超出上限255")
    private String avatar;

    @jakarta.validation.constraints.Min(0)
    @jakarta.validation.constraints.Max(2)
    private Integer gender;

    @jakarta.validation.constraints.PastOrPresent(message="生日不能晚于今天")
    private LocalDate birthday;
}
