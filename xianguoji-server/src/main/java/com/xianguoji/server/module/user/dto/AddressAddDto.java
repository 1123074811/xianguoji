package com.xianguoji.server.module.user.dto;

import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class AddressAddDto {

    @NotBlank(message = "收货人不能为空")
    @Size(max=32,message="联系人最多32字")
    @Pattern(regexp="[\\p{L}][\\p{L}\\p{M} ·’.'-]{0,31}",message="请填写有效联系人姓名")
    private String consignee;

    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp="1[3-9][0-9]{9}",message="请输入正确的11位手机号")
    private String phone;

    @NotBlank(message = "省份不能为空")
    @Size(max=32,message="地区最多32字")
    @Pattern(regexp="[^<>\\p{Cc}]*",message="地区含无效字符")
    private String province;

    @NotBlank(message = "城市不能为空")
    @Size(max=32,message="地区最多32字")
    @Pattern(regexp="[^<>\\p{Cc}]*",message="地区含无效字符")
    private String city;

    @NotBlank(message = "区县不能为空")
    @Size(max=32,message="地区最多32字")
    @Pattern(regexp="[^<>\\p{Cc}]*",message="地区含无效字符")
    private String district;

    @NotBlank(message = "详细地址不能为空")
    @Size(max=128,message="详细地址最多128字")
    @Pattern(regexp="[^<>\\p{Cc}]*",message="详细地址含无效字符")
    @Pattern(regexp=".*\\p{L}.*",message="请填写街道和门牌信息")
    private String detail;

    @Size(max=16,message="标签最多16字")
    @Pattern(regexp="[^<>\\p{Cc}]*",message="标签含无效字符")
    private String tag;

    @Min(0) @Max(1)
    private Integer isDefault;

    @DecimalMin("-180") @DecimalMax("180") @Digits(integer=3,fraction=7)
    private BigDecimal longitude;

    @DecimalMin("-90") @DecimalMax("90") @Digits(integer=3,fraction=7)
    private BigDecimal latitude;

    @AssertTrue(message="请提供完整经纬度")
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isCoordinatePair() {
        return (longitude == null) == (latitude == null);
    }
}
