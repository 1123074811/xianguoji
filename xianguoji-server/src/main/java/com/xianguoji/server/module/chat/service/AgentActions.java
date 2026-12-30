package com.xianguoji.server.module.chat.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.buyer.BuyerOperations;
import com.xianguoji.server.module.buyer.ReplacementController;
import com.xianguoji.server.module.chat.dto.ChatSendDto;
import com.xianguoji.server.module.chat.service.SupportRules.Answer;
import com.xianguoji.server.module.order.dto.RefundApplyDto;
import com.xianguoji.server.module.order.entity.Order;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xianguoji.server.module.order.entity.OrderItem;
import com.xianguoji.server.module.order.mapper.OrderItemMapper;
import com.xianguoji.server.module.order.mapper.OrderMapper;
import com.xianguoji.server.module.order.service.OrderService;
import com.xianguoji.server.module.order.service.RefundPricing;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AgentActions {
    private final JdbcTemplate db;
    private final OrderMapper orders;
    private final OrderItemMapper items;
    private final OrderService service;
    private final com.xianguoji.server.module.promo.service.GroupBuyService groups;
    private final BuyerOperations buyer;
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Pattern NUMBER=Pattern.compile("[A-Za-z0-9]{8,48}");

    public Answer prepare(long uid, SupportDesk.Session s, ChatSendDto dto, String task) {
        String query=dto.getContent();
        String no=dto.getOrderNo()!=null?dto.getOrderNo():s.orderNo();
        var explicit=NUMBER.matcher(query);
        if (explicit.find()) {
            no=explicit.group();
            if (explicit.find() || (dto.getOrderNo()!=null && !dto.getOrderNo().equals(no)))
                return new Answer("请一次选择一笔订单。",List.of(Map.of("kind","orders")));
        }
        var owned=db.queryForList("""
                SELECT id FROM `order` WHERE user_id=? AND (? IS NULL OR order_no=?) ORDER BY id DESC LIMIT 2
                """,Long.class,uid,no,no);
        if (owned.size()!=1) return new Answer(owned.isEmpty()?"未找到可查看的订单，请从我的订单选择。":
                "请从对应订单进入咨询，再告诉我需要办理的事项。",List.of(Map.of("kind","orders")));
        var order=orders.selectById(owned.get(0));
        String number=order.getOrderNo();
        var link=Map.<String,Object>of("kind","detail","orderNo",number,"title","查看订单与售后");
        int status=order.getStatus();
        String state=com.xianguoji.server.common.enums.OrderStatus.of(status).getDesc();
        String prefix="尾号 "+number.substring(Math.max(0,number.length()-4))+" · "+state+"。";
        var card=new LinkedHashMap<String,Object>();
        card.put("kind","action");
        card.put("action",task);
        card.put("orderNo",number);
        card.put("state",status);
        card.put("id",order.getId());
        String prompt;
        switch(task) {
            case "INVOICE" -> {
                var progress=db.queryForList("SELECT state FROM invoice_progress WHERE order_id=?",String.class,order.getId());
                if (status!=5 || order.getPayStatus()!=1 || order.getPayAmount().signum()<=0)
                    return new Answer(prefix+"仅已完成且有实付金额的订单可申请开票。",List.of(link));
                if (!progress.isEmpty() && !Set.of("more","rejected").contains(progress.get(0)))
                    return new Answer(prefix+"已有开票申请，可在账单中查看进度。",List.of(Map.of("kind","bills")));
                card.put("title","申请开票");
                prompt="请填写发票抬头，确认后交由商家处理。";
            }
            case "PICKUP_CHANGE" -> {
                if (order.getDeliveryType()!=2) return new Answer(prefix+"配送订单不能直接改成自提，请联系店员协调。",List.of(link));
                if (status!=4) return new Answer(prefix+"仅「待自提」订单可提交改约，请届时再申请或联系店员。",List.of(link));
                card.put("title","申请自提改约");
                prompt="请填写希望自提的日期和时间，最终安排以店员回复为准。";
            }
            case "PARTIAL" -> {
                if (status!=5 || order.getPayStatus()!=1)
                    return new Answer(prefix+"完成订单后才能按件申请退款。现在如需调整，请申请人工客服，避免误退整单。",List.of(link));
                var match=Pattern.compile("退(?:其中|掉)?([1-9][0-9]{0,3}|[一二两三四五六七八九十])(?:份|盒|袋|件|箱|个)").matcher(query);
                if (!match.find()) return new Answer(prefix+"请告诉我要退几件，例如「只退一件」。也可以在订单详情选择商品。",List.of(link));
                int count=SupportRules.number(match.group(1));
                if (match.find() || count<1) return new Answer(prefix+"请一次选择一种商品和数量。",List.of(link));
                if (order.getGoodsAmount().signum()<=0 || order.getPayAmount().compareTo(order.getDeliveryFee())<=0)
                    return new Answer(prefix+"没有可分摊的实付商品金额。",List.of(link));
                var lines=items.selectList(new LambdaQueryWrapper<OrderItem>().eq(OrderItem::getOrderId,order.getId())
                        .orderByAsc(OrderItem::getId).last("LIMIT 9"));
                if (lines.size()>8) return new Answer(prefix+"商品较多，请在订单详情逐项选择。",List.of(link));
                var options=new ArrayList<Map<String,Object>>();
                for (var item:lines) {
                    if (count>item.getQuantity()-ReplacementController.used(db,item.getId())) continue;
                    java.math.BigDecimal amount;
                    try { amount=RefundPricing.partial(order,item,count); }
                    catch (BizException unavailable) { continue; }
                    var option=new LinkedHashMap<>(card);
                    option.put("item",item.getId());
                    option.put("quantity",count);
                    option.put("amount",amount.toPlainString());
                    option.put("title","申请退款 ¥"+amount.toPlainString());
                    option.put("label",item.getProductName()+" · "+item.getSpecName()+" × "+count);
                    options.add(option);
                }
                if (options.isEmpty()) return new Answer(prefix+"请核对剩余可售后数量及金额。",List.of(link));
                return new Answer(prefix+"请核对要退的商品和数量，选择一项填写原因。金额按商品实付比例计算，不含运费，提交后由商家审核。",options);
            }
            default -> throw invalid();
        }
        return new Answer(prefix+prompt,List.of(card));
    }

    private BizException invalid() {
        return new BizException(ResultCode.CONFLICT,"操作已失效，请重新咨询并核对订单");
    }

    public Answer confirm(long uid,ChatSendDto dto,String cards) {
        String input=Objects.toString(dto.getActionInput(),"").strip();
        if (cards==null || input.isEmpty() || input.length()>150 || input.chars().anyMatch(Character::isISOControl)) throw invalid();
        Long selected=dto.getActionItemId();
        if (selected!=null && !"PARTIAL".equals(dto.getConfirmAction())) throw invalid();
        JsonNode card=null;
        try {
            for (var node:JSON.readTree(cards)) {
                if ("action".equals(node.path("kind").asText()) && dto.getConfirmAction().equals(node.path("action").asText())) {
                    if (selected!=null && selected.longValue()!=node.path("item").asLong()) continue;
                    if (card!=null) throw invalid();
                    card=node;
                }
            }
        } catch (JsonProcessingException e) { throw invalid(); }
        if (card==null) throw invalid();
        String no=card.path("orderNo").asText();
        long id=card.path("id").asLong();
        if ("PARTIAL".equals(dto.getConfirmAction())) groups.lockForOrder(no);
        if (db.queryForList("SELECT id FROM `order` WHERE id=? AND order_no=? AND user_id=? AND status=? FOR UPDATE",
                Long.class,id,no,uid,card.path("state").asInt()).isEmpty()) throw invalid();
        String result;
        switch(dto.getConfirmAction()) {
            case "INVOICE" -> {
                buyer.invoice(uid,no,input);
                return new Answer("已提交开票申请，商家处理后可在账单中查看。",List.of(Map.of("kind","bills")));
            }
            case "PICKUP_CHANGE" -> {
                buyer.fulfillment(no,input,uid,null);
                result="已提交改约申请，请等待店员确认。";
            }
            case "PARTIAL" -> {
                Order order=orders.selectById(id);
                var item=items.selectById(card.path("item").asLong());
                int count=card.path("quantity").asInt();
                if (item==null || !order.getId().equals(item.getOrderId()) ||
                        count>item.getQuantity()-ReplacementController.used(db,item.getId())) throw invalid();
                if (order.getPayStatus()!=1 || !RefundPricing.partial(order,item,count).toPlainString().equals(card.path("amount").asText())) throw invalid();
                var refund=new RefundApplyDto();
                refund.setOrderNo(no);
                refund.setOrderItemId(item.getId());
                refund.setQuantity(count);
                refund.setType(1);
                refund.setReason(input);
                service.applyRefund(uid,refund);
                result="已提交部分退款申请，等待商家审核，尚未退款。";
            }
            default -> throw invalid();
        }
        return new Answer(result,List.of(Map.of("kind","detail","orderNo",no,"title","查看处理进度")));
    }
}
