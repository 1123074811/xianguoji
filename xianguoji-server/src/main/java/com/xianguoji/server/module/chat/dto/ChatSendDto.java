package com.xianguoji.server.module.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class ChatSendDto {

    @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]{1,80}")
    private String clientMessageId;
    @Size(max = 48)
    private String orderNo;
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long skuId;
    private Long version;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long replyToId;

    // Only a server-issued action on the last assistant turn can be confirmed.
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    @jakarta.validation.constraints.Pattern(regexp="INVOICE|PICKUP_CHANGE|PARTIAL")
    private String confirmAction;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    @Size(max=150)
    private String actionInput;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    @jakarta.validation.constraints.Positive
    private Long actionItemId;

    /** text / product / image */
    @NotBlank(message = "消息类型不能为空")
    @jakarta.validation.constraints.Size(max=24,message="长度或数量超出上限24")
    private String msgType;

    /** 文字内容（msgType=text时必填） */
    @Size(max = 2000)
    private String content;

    /** 商品ID（msgType=product时必填） */
    @jakarta.validation.constraints.Positive(message="编号必须为正整数")
    private Long productId;

    /** 图片URL列表（msgType=image时必填） */
    @jakarta.validation.constraints.Size(max=9,message="长度或数量超出上限9")
    private List<@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=512) String> images;
}
