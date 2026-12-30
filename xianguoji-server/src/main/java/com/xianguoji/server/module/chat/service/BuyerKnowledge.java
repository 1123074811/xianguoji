package com.xianguoji.server.module.chat.service;

import com.xianguoji.server.module.chat.service.SupportRules.Answer;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** A policy question must not select an order or offer to execute a transaction. */
@Service
@RequiredArgsConstructor
public class BuyerKnowledge {
    private final JdbcTemplate db;
    @Value("${xianguoji.demo.enabled:false}") private boolean demo;
    @Value("${xianguoji.sms.provider:mock}") private String sms;

    private static final Pattern DAMAGE=Pattern.compile("坏果|坏了|烂了|压坏|破损|发霉|变质|腐烂|压烂|烂果|磕坏|压伤");
    private static final Pattern MISSING=Pattern.compile("漏发|少发|错发|发错|少件|漏装|少了[一二两三四五六七八九十0-9]+[盒份袋件箱个]");
    private static final Pattern PROTECTED=Pattern.compile(
            "人工|客服|店员|没解决|不满意|投诉|赔偿|不转|吃坏|异物|多扣|重复扣|过敏|中毒|不舒服");
    private static final Pattern LIVE=Pattern.compile(
            "进度|查一下|查订单|查退款|查物流|到哪|到账|还有多少|剩多少|哪一单|[A-Za-z0-9]{8,}");
    private static final String DAMAGE_TITLE="收到坏果或破损怎么办";
    private static final String MISSING_TITLE="少发或发错商品怎么办";

    static String topic(String q) {
        if (MISSING.matcher(q).find() || q.contains("收到的商品不对")) return MISSING_TITLE;
        if (DAMAGE.matcher(q).find()) return DAMAGE_TITLE;
        if (q.contains("无理由") && q.contains("退")) return "生鲜支持七天无理由退货吗";
        if (q.matches(".*(退款|售后).*(拒绝|拒了|驳回).*") || q.contains("申请复核")) return "退款被拒绝怎么办";
        if (q.matches(".*(部分退款|按件退款|退一件).*(怎么算|如何计算|怎么计算|算法|退运费|包含运费).*"))
            return "部分退款怎么算";
        if (q.matches(".*(退款|售后).*(照片|拍照|凭证|材料|资料|证据).*")) return "售后需要哪些凭证";
        if (q.matches(".*(补发|换货).*(怎么办|怎么申请|如何申请|流程|条件|吗)$|.*(如何|怎么|在哪|能否).*(补发|换货).*"))
            return "如何申请补发或换货";
        if (q.matches(".*(怎么|如何|在哪).*(申请发票|开票|开发票).*|.*发票申请入口.*")) return "怎么申请发票";
        if (q.matches(".*(积分|成长值).*(怎么算|如何计算|怎么计算|怎么获得|怎么累计|如何累计|怎么算的|怎么来的).*"))
            return "积分和成长值怎么算";
        if (q.matches(".*(自提|取货).*(带什么|出示什么|准备什么|要什么).*")) return "自提需要带什么";
        return q;
    }

    public Answer guidance(String raw) {
        if (raw==null || raw.length()>160) return null;
        String q=raw.replaceAll("[\\s　]+","").replaceFirst("[。？！?!]+$","");
        if (q.isEmpty() || PROTECTED.matcher(q).find() || LIVE.matcher(q).find()) return null;
        if (q.matches(".*(退款|退货).*(了吗|几号|什么时候|多少天|退回来了).*")) return null;
        if (q.matches(".*(支付|付款|退款).*(真扣|真的扣|真金白银|模拟|真实|真的付|实际扣).*"))
            return new Answer(demo?"当前为演示环境，支付和退款均为模拟操作，不会实际扣款或转账。":"演示支付已关闭，真实支付尚未接入。");
        if (q.matches(".*短信.*(真的|真实|模拟|收不到|发出|发送).*|.*收不到.*(短信|验证码).*"))
            return new Answer(demo && "mock".equals(sms)?"当前使用模拟短信，不会向手机发送真实短信。请按演示登录页提示操作，勿向客服透露验证码。":"当前无法发送真实短信，请联系店员核实。");
        String key=topic(q);
        boolean dispute=key.equals(DAMAGE_TITLE) || key.equals(MISSING_TITLE);
        // A scoped question can use a published alias. Never intercept a live amount or explicit action.
        if (!dispute && key.equals(q) && !q.matches(".*(如何|怎么|什么|哪里|在哪|为什么|能否|多久|吗|规则|有效期|无理由|用不了|入口|不能用|能改|可以改|拍照|凭证|反馈|拒绝|申请复核).*")) return null;
        var answer=lookup(db,key);
        if (answer==null && !key.equals(q)) answer=lookup(db,q);
        if (answer==null) {
            if (dispute || !key.equals(q) || q.contains("无理由"))
                return SupportRules.offer("需要根据商品和具体情况核实。需要我帮你申请人工客服吗？","请帮我申请人工客服处理售后");
            return null;
        }
        if (!dispute) return answer;
        var offer=SupportRules.offer(answer.text()+"\n需要我帮你申请人工客服吗？","请帮我申请人工客服处理售后");
        return new Answer(offer.text(),List.of(offer.cards().get(0),answer.cards().get(0)));
    }

    static Answer lookup(JdbcTemplate db,String query) {
        return db.query("""
                SELECT id,version,answer,question FROM support_faq WHERE status='PUBLISHED'
                AND (valid_until IS NULL OR valid_until>=CURRENT_DATE)
                AND (question=? OR FIND_IN_SET(?,REPLACE(aliases,'，',','))>0)
                ORDER BY id DESC LIMIT 1
                """,(r,i)->new Answer(r.getString("answer"),
                List.of(Map.of("kind","faq","id",r.getLong("id"),"version",r.getInt("version"),"title",r.getString("question")))),query,query)
                .stream().findFirst().orElse(null);
    }
}
