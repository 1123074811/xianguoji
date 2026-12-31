package com.xianguoji.server.module.chat.service;

import com.xianguoji.server.module.buyer.BuyerOperations;
import com.xianguoji.server.module.chat.dto.ChatSendDto;
import com.xianguoji.server.module.chat.service.SupportRules.Answer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.regex.Pattern;

/** Plans carry tool names only. User identity and order context never come from a model. */
@Service
@RequiredArgsConstructor
public class SupportAgent {
    private final org.springframework.jdbc.core.JdbcTemplate db;
    private final BuyerOperations buyer;
    private final SupportRules rules;
    private final AgentActions actions;
    private final BuyerKnowledge knowledge;

    public Answer guidance(String query) {
        return knowledge.guidance(query);
    }

    public void trace(long mid,String tool,String outcome) {
        db.update("INSERT INTO chat_tool_run(message_id,tool,outcome) VALUES(?,?,?)",mid,tool,outcome);
    }
    public void record(long mid,List<Tool> tasks,Answer answer) {
        if (answer==null || answer==SupportRules.UNKNOWN) return;
        if (tasks.isEmpty()) {
            if (answer.cards().stream().anyMatch(card -> "faq".equals(card.get("kind")))) {
                trace(mid,"faq","REPLIED");
                return;
            }
            if (!answer.cards().isEmpty()) trace(mid,answer.cards().get(0).get("kind").toString(),"REPLIED");
            return;
        }
        if (tasks.size()>5) return;
        for (var task:tasks) {
            boolean action=Set.of(Tool.PARTIAL,Tool.INVOICE,Tool.PICKUP_CHANGE).contains(task);
            boolean offered=answer.cards().stream().anyMatch(c->task.name().equals(c.get("action")));
            trace(mid,task.name(),offered?"CONFIRM":action?"GUIDED":"REPLIED");
        }
    }
    public enum Tool {
        ORDER("订单"), COUPON("优惠券"), MEMBER("积分"), HOURS("营业时间"), DELIVERY("配送费"),
        PICKUP("自提点"), REFUND("退款进度"), INVOICE("发票"), PICKUP_CHANGE("改约"), PARTIAL("部分退款");
        final String query;
        Tool(String query) { this.query=query; }
    }
    private static final Pattern PART=Pattern.compile("部分退款|只退|退(?:其中|掉)?[一二三四五六七八九十两0-9]+[盒袋份件箱个]");
    private static final Pattern CHANGE=Pattern.compile("改约|改.*自提|自提.*(?:改|推迟|提前)|改.*取货|取货.*改");
    private static final Pattern MULTI=Pattern.compile("再帮|另外|顺便|还有|以及|同时|[，,。；;？?]|和");
    public static List<Tool> plan(String q) {
        if (q==null || q.length()>200) return List.of();
        var tasks=new LinkedHashSet<Tool>();
        boolean partial=PART.matcher(q).find();
        boolean change=CHANGE.matcher(q).find();
        boolean invoice=q.contains("发票") || q.contains("开票");
        boolean action=partial||change||invoice;
        if (action && q.matches(".*(不要|不想|不用|无需|别帮|不需要|取消|撤销|不退|不开).*")) return List.of();
        if (q.matches(".*(支付|付款|扣款|物流|发货|到哪|查单|包裹|快递|查.{0,4}订单|订单.{0,4}(进度|状态)|寄出|送到).*")) tasks.add(Tool.ORDER);
        if (q.matches(".*(优惠券|代金券|抵用券|用券|几张券).*")) tasks.add(Tool.COUPON);
        if (q.matches(".*(积分|成长值|会员等级|会员权益).*")) tasks.add(Tool.MEMBER);
        if (q.matches(".*(营业时间|开门|打烊|几点关门).*")) tasks.add(Tool.HOURS);
        if (q.matches(".*(运费|配送费|邮费).*") && !q.contains("这单")) tasks.add(Tool.DELIVERY);
        if (!change && q.contains("自提点")) tasks.add(Tool.PICKUP);
        if (!partial && q.contains("退款进度")) tasks.add(Tool.REFUND);
        if (invoice) tasks.add(Tool.INVOICE);
        if (change) tasks.add(Tool.PICKUP_CHANGE);
        if (partial) tasks.add(Tool.PARTIAL);
        if (!action && !tasks.contains(Tool.MEMBER) && (tasks.size()<2 || !MULTI.matcher(q).find())) return List.of();
        if (SupportRules.needsOriginalFlow(q) && !(partial && !SupportRules.needsOriginalFlow(q.replace("部分退款","").replace("只退",""))))
            return List.of();
        return List.copyOf(tasks);
    }

    public static boolean needsPlanner(String text,List<Tool> tasks) {
        return tasks.size()>1 && LocalPlanner.safe(text) && tasks.stream().noneMatch(t->t==Tool.PARTIAL || t==Tool.INVOICE || t==Tool.PICKUP_CHANGE);
    }

    public Answer run(long uid,SupportDesk.Session session,ChatSendDto dto,List<Tool> tasks) {
        if (tasks.isEmpty()) return rules.answer(uid,session,dto);
        if (tasks.size()>5) return new Answer("这次涉及的事项较多，请先选最多五项，我会逐项处理。");
        var sentences=new ArrayList<String>();
        var cards=new ArrayList<Map<String,Object>>();
        for (var task:tasks) {
            var result=switch(task) {
                case MEMBER -> new Answer(buyer.benefits(uid),List.of(Map.of("kind","points")));
                case INVOICE, PICKUP_CHANGE, PARTIAL -> actions.prepare(uid,session,dto,task.name());
                case ORDER, REFUND -> {
                    var lookup=new ChatSendDto();
                    lookup.setContent(task.query+(dto.getContent().matches(".*(付款|支付|扣款).*")?"支付 ":" ")+dto.getContent().replaceAll("[^a-zA-Z0-9]+"," "));
                    lookup.setOrderNo(dto.getOrderNo());
                    yield rules.answer(uid,session,lookup);
                }
                default -> {
                    var lookup=new ChatSendDto();
                    lookup.setContent(task.query);
                    yield rules.answer(uid,session,lookup);
                }
            };
            sentences.add((tasks.size()>1?task.query+" · ":"")+result.text());
            for (var card:result.cards()) if (!cards.contains(card)) cards.add(card);
        }
        return new Answer(String.join("\n",sentences),cards);
    }
}
