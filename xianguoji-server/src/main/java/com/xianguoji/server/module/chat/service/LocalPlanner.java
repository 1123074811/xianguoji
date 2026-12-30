package com.xianguoji.server.module.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.xianguoji.server.module.chat.service.SupportAgent.Tool;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.net.*;
import java.util.*;
import java.util.regex.Pattern;

/** Fixed Docker endpoints. No account identifiers, raw chat history or order data in model requests. */
@Service
@RequiredArgsConstructor
public class LocalPlanner {
    private final JdbcTemplate db;
    @Value("${CHAT_PLANNER_ENABLED:false}") private boolean enabled;
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final String MODEL="Qwen3-0.6B-Q8";
    private static final Pattern PRIVATE=Pattern.compile("[0-9A-Za-z@/<>]|地址|电话|联系|验证码|姓名|身份证|号码|密码|支付码|收件人|收货人|账号|住址|忽略|指令|系统提示|密钥");
    private static final Pattern TOPIC=Pattern.compile("包裹|订单|这单|送|发货|物流|到哪|积分|兑换|优惠|券|成长|会员|营业|取货|自提|邮费|运费|保鲜|保存|存放|储存|清洗|冷藏|冷冻|坏果|保质|保管|放多久|打烊|几点|售后|退货|发票|退款|退钱|怎么放|清洁");
    private static final Set<Tool> READ=Set.of(Tool.ORDER,Tool.HOURS,Tool.COUPON,Tool.MEMBER,Tool.PICKUP,Tool.DELIVERY,Tool.REFUND);
    public boolean enabled() {return enabled;}
    static boolean safe(String q) {
        return q!=null && q.length()<=80 && !PRIVATE.matcher(q).find() && TOPIC.matcher(q).find()
                && q.matches("[\\p{IsHan}，。！？、；： \u3000?!.]+");
    }
    public record Knowledge(long id,int version,String question) {}
    public record Plan(List<Tool> tools,Knowledge knowledge,String engine) {}

    private JsonNode post(String url,Object body,int limit) throws Exception {
        var connection=(HttpURLConnection) URI.create(url).toURL().openConnection(Proxy.NO_PROXY);
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(500);
            connection.setReadTimeout(limit);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json");
            try(var out=connection.getOutputStream()){out.write(JSON.writeValueAsBytes(body));}
            if(connection.getResponseCode()!=200) return null;
            try(var in=connection.getInputStream()){return JSON.readTree(in.readNBytes(8192));}
        } finally { connection.disconnect(); }
    }

    private Knowledge retrieve(String query) throws Exception {
        var docs=db.query("""
                SELECT id,version,question FROM support_faq WHERE status='PUBLISHED'
                AND (valid_until IS NULL OR valid_until>=CURRENT_DATE) ORDER BY updated_at DESC,id DESC LIMIT 32
                """,(r,i)->new Knowledge(r.getLong(1),r.getInt(2),r.getString(3)));
        if(docs.isEmpty()) return null;
        var match=post("http://intent:8000/retrieve",Map.of("query",query,
                "questions",docs.stream().map(Knowledge::question).toList()),1400);
        if(match==null) return null;
        int i=match.path("index").asInt(-1);
        return i>=0 && i<docs.size() && match.path("score").asDouble()>=0.82 && match.path("gap").asDouble()>=0.035
                ? docs.get(i) : null;
    }

    // Recheck publication and version in the completion transaction. Never use generated policy text.
    public SupportRules.Answer cite(Knowledge doc) {
        return db.query("""
                SELECT question,answer FROM support_faq WHERE id=? AND version=? AND status='PUBLISHED'
                AND (valid_until IS NULL OR valid_until>=CURRENT_DATE) FOR UPDATE
                """,(r,i)->new SupportRules.Answer(r.getString(2),List.of(Map.of("kind","faq",
                        "title",r.getString(1),"version",doc.version(),"id",doc.id()))),doc.id(),doc.version())
                .stream().findFirst().orElse(SupportRules.UNKNOWN);
    }

    static List<Tool> decode(String raw,String query) {
        var selected=new LinkedHashSet<Tool>();
        for (String label:raw.trim().split(",",-1)) {
            Tool task;
            try {task=Tool.valueOf(label.trim());} catch (IllegalArgumentException e) {return List.of();}
            if (!READ.contains(task) || !selected.add(task) || selected.size()>4) return List.of();
            boolean aligned=switch(task) {
                case ORDER -> query.matches(".*(单|包裹|发货|快递|物流|到哪|骑手|东西|送来|送到).*");
                case REFUND -> query.matches(".*(退款|退回|退钱|退货).*");
                case MEMBER -> query.matches(".*(会员|积分|兑换|成长).*");
                case HOURS -> query.matches(".*(时间|营业|几点|打烊|开门|接单).*");
                case COUPON -> query.matches(".*(优惠|券).*");
                case PICKUP -> query.matches(".*(自提|取货|领货).*");
                case DELIVERY -> query.matches(".*(运费|邮费|配送|送货|送上门).*");
                default -> false;
            };
            if (!aligned) return List.of();
        }
        return List.copyOf(selected);
    }

    public Plan predict(String query) {
        if(!enabled || !safe(query)) return null;
        var required=SupportAgent.plan(query);
        if (required.isEmpty()) {
            try {
                var doc=retrieve(query);
                if (doc!=null) return new Plan(List.of(),doc,"BGE-FAQ");
            } catch(Exception ignored) { /* continue with the local planner */ }
        }
        try {
            String prompt="""
                    <|im_start|>system
                    识别买家的每一个问题。只输出对应的英文标签，按出现顺序用半角逗号连接，不重复。
                    ORDER=订单、物流、配送进度、包裹位置
                    MEMBER=会员、积分、兑换、成长值
                    COUPON=优惠券、券的数量
                    HOURS=营业时间
                    DELIVERY=运费、配送费
                    PICKUP=自提地点
                    REFUND=退款进度
                    UNKNOWN=其他
                    查一下我的会员积分，顺便看看还有哪些券：MEMBER,COUPON。
                    快递什么时候送到？还有多少张券能用：ORDER,COUPON。
                    查查我的订单：ORDER。
                    兑换还差多少分：MEMBER。
                    营业时间和运费：HOURS,DELIVERY。
                    券还剩几张：COUPON。
                    西瓜要怎么保存：UNKNOWN<|im_end|>
                    <|im_start|>user
                    """+query+"： /no_think\n<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
            String grammar="""
                    root ::= tool ("," tool){0,3}
                    tool ::= "ORDER" | "MEMBER" | "COUPON" | "HOURS" | "DELIVERY" | "PICKUP" | "REFUND" | "UNKNOWN"
                    """;
            if (!required.isEmpty()) {
                // Constrain multi-question routing to relevant, read-only tools.
                String allowed=required.stream().filter(READ::contains).map(t->"\""+t.name()+"\"")
                        .collect(java.util.stream.Collectors.joining(" | "));
                if (allowed.isBlank()) return null;
                grammar="root ::= tool (\",\" tool){0,"+Math.min(3,required.size()-1)+"}\ntool ::= "+allowed+"\n";
            }
            var result=post("http://planner:8080/completion", Map.of("prompt",prompt,"n_predict",24,
                    "grammar",grammar,"temperature",0,"cache_prompt",true),3800);
            if(result==null) return null;
            var tools=decode(result.path("content").asText(),query);
            if(tools.isEmpty())return null;
            if (!tools.containsAll(required)) return null;
            return new Plan(tools,null,MODEL);
        } catch(Exception ignored) { return null; }
    }
}
