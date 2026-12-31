package com.xianguoji.server.module.chat.service;

import com.xianguoji.server.common.enums.OrderStatus;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.chat.dto.ChatSendDto;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class SupportRules {
    private final JdbcTemplate db;
    public record Answer(String text, List<Map<String,Object>> cards, String recommendations) {
        public Answer(String text,List<Map<String,Object>> cards) { this(text,cards,null); }
        public Answer(String text) { this(text,List.of()); }
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    record Selection(String term,String taste,Long productId,Long skuId,int count,BigDecimal budget,List<Long> options) {
        String encode() {
            try { return JSON.writeValueAsString(this); }
            catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
        }

        static Selection read(String value) {
            if (value==null || value.isBlank()) return null;
            try {
                if (value.startsWith("{")) return JSON.readValue(value,Selection.class);
                // Before follow-up edits only sku:quantity:budget tuples were stored.
                var rows=value.split(",");
                var first=rows[0].split(":");
                var ids=Arrays.stream(rows).map(r->Long.valueOf(r.split(":")[0])).toList();
                return new Selection("","",null,null,Integer.parseInt(first[1]),new BigDecimal(first[2]),ids);
            } catch (JsonProcessingException | NumberFormatException | IndexOutOfBoundsException ex) {
                return null;
            }
        }
    }

    private static final String PERSON = "(?:人工(?:客服|服务)?+|店员|真人(?:客服)?|客服人员|客服)";
    private static final Pattern DECLINE = Pattern.compile(
            "(?:不要|不用|无需|别|不想|不需要|先不|暂不|不必|不想再|不转|不找|不申请|不想要|没说要|不要求|不要再|不愿意|不希望|没让你|不让你|不想请|不想让|不打算|不麻烦|不想麻烦)(?:再|帮我|给我|麻烦你|替我|现在|去|直接|先|自动|你|请|马上){0,4}"
            + "(?:申请|转接?|联系|接通|找|叫|安排|呼叫|麻烦|让|换成|切换到)?(?:一下|个|一位|一名|到)?" + PERSON
            + "|取消(?:转接?|申请)?" + PERSON + "|" + PERSON + "(?:不用了|算了)");
    private static final Pattern ASK = Pattern.compile(
            "(?:怎么|如何|哪里|能不能取消|可以取消|拒绝|之前|已经|上次|刚才|刚刚|一直|还没|无法|如果|假如|假设|什么时候|找不到|在哪|几点|时间|何时|多久|为什么|为啥|收费|上班|下班|在线|在吗|有没|有没有|能做什么|什么意思|是不是)");
    private static final Pattern REQUEST = Pattern.compile(
            "^(?:人工|人工客服|人工服务|真人客服|店员)[！!。]*$|"
            + "(?:转接?|找|接通|申请|呼叫|安排|叫|联系|换成|切换到|需要|我要|我想要|请让|麻烦)(?:一下|一位|一名|个|到|给|下)?"
            + PERSON + "(?!时间|电话|费用|费|成本|种植|采摘|配送|分拣|包装|智能|处理的)");
    private static final Pattern ADVICE = Pattern.compile(
            "人工客服|人工服务|转人工|找人工|真人客服|联系店员|找店员|联系客服|找客服|客服在线|客服几点|客服上班|^有人工吗|^人工[？?]");
    private static final Pattern RESOLVED = Pattern.compile(
            "(?:(?:谢谢你?|多谢|好的)[，,！!。 ]*)?(?:已解决|解决了|已经解决了|问题解决了|有帮助|明白了|知道了|懂了)[！!。]*(?:[，,]?(?:谢谢你?|多谢)[！!。]*)?");
    private static final Pattern UNRESOLVED = Pattern.compile("还没好|没能解决|未解决|没解决|没有解决|没看明白|没听懂|没用|答错了|没有帮助|没帮助|没说清楚|不对呀|没回答我的问题|答非所问|听不懂|没帮到|还是不行|解决不了|没看懂|不满意");
    private static final Pattern COMPLAINT = Pattern.compile("坏了|烂|压坏|变质|发霉|中毒|过敏|不舒服|少发|少件|漏发|错发|投诉|吃坏|异物|多扣|重复扣|部分退款|只退|赔偿");
    private static final Pattern PRICE = Pattern.compile("(?:预算|不超[过]?|最多|不高于|上限)?(\\d{1,7}(?:\\.\\d{1,2})?)\\s*(元|块|以内|以下)");
    private static final Pattern QUANTITY = Pattern.compile("(\\d{1,6}|[一二两三四五六七八九十])\\s*([盒份箱袋个包斤])");
    private static final Pattern ORDINAL = Pattern.compile("第([1-9一二三四五六七八九十])(?![0-9一二三四五六七八九十])(?:个|款|种|份|项)?");
    private static final Pattern EDIT = Pattern.compile(
            "^(?:那|如果|只|我想|我|这款|这个|还是|就|总预算|预算|总共|一共|改到|改成|改为|换成|调整到|买|要|来|最多|不超过|不超|加到|减到|只要|[，, ])*+"
            + "(?:[0-9一二两三四五六七八九十.]+(?:盒|份|箱|袋|个|包|斤|元|块|以内|以下))"
            + "(?:以内|以下|呢|吧|吗|可以吗|行吗|还有吗|多少钱|有货吗|怎么样|[？?！!。 ])*$");
    private static final Pattern PRODUCT_TERM = Pattern.compile("零食|小吃|坚果|果干|苹果|草莓|葡萄|香蕉|西瓜|橙|桃|梨|蓝莓|芒果|车厘子|荔枝|榴莲|樱桃|柚|火龙果|猕猴桃|菠萝|柑|橘|提子|凤梨|哈密瓜|牛油果|椰子|山竹|龙眼|杨梅|柠檬|枇杷");
    private static final Pattern ORDER = Pattern.compile("付款|支付|扣款|收款|订单|查单|物流|包裹|快递进度|到哪|发货|送达|送到|取货|什么时候能提|多久|还没到|退款|退货|售后|取消|这一单|这单|那单");

    static boolean needsOriginalFlow(String q) {
        String text=q.replaceAll("\\s+","");
        return DECLINE.matcher(text).find() || ADVICE.matcher(text).find() ||
                UNRESOLVED.matcher(text).find() || COMPLAINT.matcher(text).find();
    }

    public static String handoffReason(String query) {
        String text = query.replaceAll("\\s+","");
        if (DECLINE.matcher(text).find()) return null;
        for (String part : text.split("[，,。！!；;]")) {
            if (!ASK.matcher(part).find() && REQUEST.matcher(part).find()) {
                if (COMPLAINT.matcher(text).find()) return "售后争议";
                if (text.contains("图片")) return "图片核实";
                if (text.contains("售后")) return "售后咨询";
                if (text.contains("未解决")) return "问题未解决";
                return "买家申请人工客服";
            }
        }
        return null;
    }

    public static Answer offer(String text,String request) {
        return new Answer(text,List.of(Map.of("kind","requestStaff","request",request,"confirm",true)));
    }

    public void bindOrder(long uid, String orderNo) {
        if (orderNo == null) return;
        if (db.queryForObject("SELECT COUNT(*) FROM `order` WHERE user_id=? AND order_no=?",Integer.class,uid,orderNo)!=1)
            throw new BizException(ResultCode.NOT_FOUND,"未找到可查看的订单");
        db.update("UPDATE chat_session SET order_no=? WHERE user_id=?",orderNo,uid);
    }

    public static final Answer UNKNOWN = new Answer("我还没听懂。可以说「查退款进度」「自提点在哪」或「30元以内推荐水果」，也可以申请转人工。",
            List.of(Map.of("kind","requestStaff","request","问题未解决，请帮我申请人工客服","recovery",true)));

    public static final Answer REPEATED = new Answer("抱歉，还是没能帮到你。需要我帮你转人工吗？店员能看到前面的对话，不用重说。",
            List.of(Map.of("kind","requestStaff","request","问题未解决，请帮我申请人工客服","recovery",true,"confirm",true)));

    public Answer answer(long uid, SupportDesk.Session session, ChatSendDto dto) {
        String q = dto.getContent().trim();
        String text=q.replaceAll("\\s+","");
        if (RESOLVED.matcher(text).matches())
            return new Answer("很高兴帮到你。还有其他问题，随时问我。");
        if (text.matches("(?:好[的啊]?[，, ]*)?(?:谢谢你?|多谢|感谢|辛苦了)[啦啊！!。]*"))
            return new Answer("不客气，有需要随时问我。");
        if (DECLINE.matcher(text).find()) {
            q=DECLINE.matcher(text).replaceAll("").replaceAll("^[，,。！!]+|[，,。！!]+$","");
            if (COMPLAINT.matcher(q).find())
                return new Answer("好的，我不会申请人工客服。你可以在订单详情查看售后选项，部分退款需由店员核实。");
            if (!ORDER.matcher(q).find() && !PRODUCT_TERM.matcher(q).find() && !q.contains("推荐"))
                return new Answer("好的，我会继续为你解答。");
        } else if (ADVICE.matcher(text).find() && text.matches(".*(几点|上班|下班|工作时间|值班时间).*")) {
            return offer("我查不到具体的值班时间。需要我帮你申请人工客服吗？店员接待后会在这里回复。","请帮我申请人工客服");
        } else if (ADVICE.matcher(text).find()) {
            return offer("需要我帮你申请人工客服吗？店员能看到这段对话，等待时你也可以继续留言。","请帮我申请人工客服");
        } else if (COMPLAINT.matcher(text).find()) {
            return offer("这类售后问题需要店员核实。需要我帮你申请人工客服吗？可以补充照片，申请客服不会自动退款。","请帮我申请人工客服处理售后");
        } else if (UNRESOLVED.matcher(text).find()) {
            return offer("抱歉，刚才没能帮到你。需要我请店员跟进吗？之前的情况不用重说。","问题未解决，请帮我申请人工客服");
        }
        if (q.matches(".*(降价|到货).*(提醒|通知|订阅).*"))
            return new Answer("在商品详情订阅提醒，已订阅的商品可在「我的 → 降价与到货提醒」管理。",List.of(Map.of("kind","alerts")));
        if (q.contains("服务工单") || q.contains("客服评价"))
            return new Answer("在「我的 → 服务工单与评价」查看接待记录。也可以点聊天页右上角的「服务工单」。",List.of(Map.of("kind","tickets")));
        if (q.matches(".*(含运费|含配送费).*")) return new Answer("商品推荐按商品总预算筛选，含运费的金额请在结算页核对。");
        if (q.matches(".*(运费|配送费|邮费|免邮|起送|配送与自提).*") && dto.getOrderNo()==null && !q.contains("这单")) return delivery();
        if (q.matches(".*(自提点|自提地址|哪里自提).*")) return pickup();
        if (q.matches(".*(营业|开门|关门|联系电话|店铺电话|客服热线|几点.*接单|接单时间).*")) return shop();
        if (q.contains("优惠券") || q.contains("用券")) {
            long count=db.queryForObject("SELECT COUNT(*) FROM user_coupon WHERE user_id=? AND status=0 AND expire_at>NOW()",Long.class,uid);
            return new Answer("您有 "+count+" 张未使用且未过期的优惠券。结算时请选择符合金额门槛和商品范围的券，具体抵扣以结算页为准。",
                    List.of(Map.of("kind","coupons")));
        }
        if (ORDER.matcher(q).find() || dto.getOrderNo()!=null || q.contains("这单")) {
            String selected = dto.getOrderNo()!=null ? dto.getOrderNo() : session.orderNo();
            if (dto.getOrderNo()==null && q.matches("查订单|我的订单|换一单|选择订单|其他订单|申请售后|售后服务")) selected=null;
            var explicit = Pattern.compile("[A-Za-z0-9]{8,48}").matcher(q);
            if (explicit.find()) selected = explicit.group();
            return orders(uid,selected,q);
        }
        boolean named=PRODUCT_TERM.matcher(q).find() || q.contains("水果") || dto.getProductId()!=null;
        var nth=ORDINAL.matcher(q);
        boolean indexed=!named && nth.find();
        boolean follow=indexed || (!named && q.length()<=60 && EDIT.matcher(q).matches());
        if (named || follow || q.matches(".*(推荐|选购|有货|库存|多少钱|预算).*")) {
            Selection prior=follow ? Selection.read(session.recommendations()) : null;
            if (prior==null && (indexed || (follow && (!q.contains("预算") || q.matches(".*(改|调|换).*")))))
                return new Answer("你想看哪种商品？可以说「30元以内推荐两盒水果」。");
            if (indexed && q.matches(".*(不要|不用|别选|不想|不买|不考虑|过敏|除了).*"))
                return new Answer("可以告诉我想看的商品名称，我会重新筛选。");
            Long sku=prior==null?dto.getSkuId():prior.skuId();
            if (indexed) {
                int index=number(nth.group(1))-1;
                if (index>=prior.options().size() || nth.find())
                    return new Answer("请从上次推荐中选择一款，或告诉我新的商品名称。",List.of(),prior.encode());
                sku=prior.options().get(index);
            }
            // Remove the ordinal so that “第二个” does not mean two units.
            String constraints=indexed?ORDINAL.matcher(q).replaceFirst(""):q;
            var amount=PRICE.matcher(constraints);
            var quantity=QUANTITY.matcher(constraints);
            int count=quantity.find()?number(quantity.group(1)):prior==null?1:prior.count();
            if (count<1 || count>999 || quantity.find() || constraints.matches(".*([0-9]+[.][0-9]+|[一二两三四五六七八九十]{2,})[盒份箱袋个包斤].*"))
                return clarify("请用数字指定一个完整的购买份数，例如「改成3盒」。",prior);
            if (q.matches(".*(含运费|含配送费|每盒|单价|一共几斤|每斤|以上|介于|[0-9]到[0-9]+元|[0-9一二两三四五六七八九十]斤).*"))
                return clarify("请提供商品总预算和购买份数，运费及优惠请在结算页核对。",prior);
            boolean priced=amount.find();
            BigDecimal limit=priced?new BigDecimal(amount.group(1)):prior==null?BigDecimal.valueOf(-1):prior.budget();
            if ((!priced && q.matches(".*(预算|不超|以内|以下|元|块).*")) || amount.find()
                    || constraints.matches(".*(-[0-9]|[0-9]{8}|[0-9]+[.][0-9]{3}).*"))
                return clarify("请用数字告诉我一个商品总预算，例如「30元以内的苹果」。",prior);
            String filters=prior==null?q:prior.term()+prior.taste();
            return products(filters,prior==null?dto.getProductId():prior.productId(),sku,count,limit,prior);
        }
        if (q.matches("你好[！!]?|您好|在吗|帮助")) return new Answer("您好，我可以查订单、看售后、推荐水果或回答配送问题。需要店员帮忙时，发「转人工」即可申请。");
        Answer exact=BuyerKnowledge.lookup(db,q);
        return exact==null?UNKNOWN:exact;
    }

    private Answer orders(long uid,String selected,String query) {
        var cards = db.query("""
                SELECT o.id,o.order_no,o.status,o.created_at,o.delivery_type,o.pay_amount,o.pay_method,
                o.pay_status,o.delivery_fee,p.name point,
                (SELECT product_name FROM order_item WHERE order_id=o.id ORDER BY id LIMIT 1) item
                FROM `order` o LEFT JOIN pickup_point p ON o.pickup_point_id=p.id
                WHERE o.user_id=? AND (? IS NULL OR o.order_no=?) ORDER BY o.id DESC LIMIT 6
                """,(r,i)-> {
            Map<String,Object> card=new LinkedHashMap<>();
            String no=r.getString("order_no");
            int status=r.getInt("status");
            card.put("kind","order");
            card.put("orderNo",no);
            card.put("title",Objects.toString(r.getString("item"),"订单")+" · 尾号 "+no.substring(Math.max(0,no.length()-4)));
            card.put("state",OrderStatus.of(status).getDesc());
            card.put("time",r.getTimestamp("created_at").toLocalDateTime().toString().replace('T',' '));
            card.put("fulfilment",r.getInt("delivery_type")==1?"同城配送":"到店自提");
            if (status==4 && r.getString("point")!=null) card.put("point",r.getString("point"));
            card.put("paid",r.getInt("pay_status")==1 || r.getInt("pay_status")==2);
            card.put("refundable",r.getInt("pay_status")==1 && OrderStatus.isRefundableStatus(status));
            card.put("fee",r.getBigDecimal("delivery_fee").toPlainString());
            card.put("amount",r.getBigDecimal("pay_amount").toPlainString());
            card.put("offline","OFFLINE".equals(r.getString("pay_method")));
            card.put("mock","MOCK".equalsIgnoreCase(r.getString("pay_method")) || "SANDBOX".equals(r.getString("pay_method")));
            card.put("zero","ZERO".equals(r.getString("pay_method")));
            return card;
        },uid,selected,selected);
        if (cards.isEmpty()) {
            db.update("UPDATE chat_session SET order_no=NULL WHERE user_id=?",uid);
            return new Answer("未找到可查看的订单，请从「我的订单」进入对应订单咨询。",List.of(Map.of("kind","orders")));
        }
        if (cards.size()>1) {
            db.update("UPDATE chat_session SET order_no=NULL WHERE user_id=?",uid);
            cards.forEach(c->{
                c.put("select",true);
                c.put("afterSale",query.matches(".*(售后|退款|退货).*"));
            });
            cards.add(Map.of("kind","orders"));
            return new Answer("请选择要咨询的订单。更早的订单可从「我的订单」进入。",cards);
        }
        var c=cards.get(0);
        String no=c.get("orderNo").toString();
        bindOrder(uid,no);
        var refunds=db.query("""
                SELECT f.amount,f.status,f.refund_channel,f.handled_at,
                       i.product_name,i.spec_name,l.quantity
                FROM refund f JOIN `order` o ON o.id=f.order_id
                LEFT JOIN refund_line l ON l.refund_id=f.id
                LEFT JOIN order_item i ON i.id=l.item_id AND i.order_id=o.id
                WHERE o.user_id=? AND f.user_id=? AND o.order_no=? ORDER BY f.id DESC LIMIT 1
                """,(r,i)-> {
            if (r.getString("product_name")!=null && query.matches(".*(退款|售后|退货).*")) {
                String line=r.getString("product_name")+" · "+r.getString("spec_name")+" × "+r.getInt("quantity");
                c.put("title",line+" · 尾号 "+no.substring(Math.max(0,no.length()-4)));
            }
            String state=switch(r.getInt("status")) {
                case 0 -> "待审核"; case 1 -> "已同意，等待退款确认"; case 2 -> "已拒绝"; case 3 -> "已退款"; default -> "请联系店员核实";
            };
            return ("MOCK".equalsIgnoreCase(r.getString("refund_channel")) || Boolean.TRUE.equals(c.get("mock"))?"模拟":"")
                    +"退款申请 ¥"+r.getBigDecimal("amount")+"，"+state
                    +(r.getTimestamp("handled_at")==null?"":"，处理时间 "+r.getTimestamp("handled_at").toLocalDateTime().toString().replace('T',' '));
        },uid,uid,no);
        String text="这笔订单目前"+c.get("state")+"。";
        if(query.matches(".*(支付|扣款|付款|收款).*")) {
            if(Boolean.TRUE.equals(c.get("zero"))) text+="本单应付 ¥0.00，无需付款。";
            else if(Boolean.TRUE.equals(c.get("paid"))) {
                text+=(Boolean.TRUE.equals(c.get("mock"))?"模拟支付已确认，没有真实扣款。":"已确认收款。")
                        +"原订单金额 ¥"+c.get("amount")+"。";
            } else if("已取消".equals(c.get("state"))) text+="订单已关闭，无需再付款。";
            else if(Boolean.TRUE.equals(c.get("offline"))) text+="已选择线下付款，店员还未确认收款。";
            else text+="订单尚未确认收款。如已付款，请进入收银台刷新查单，切勿重复付款。";
        }
        if (query.contains("运费") || query.contains("配送费") || query.contains("邮费")) text+="这单配送费为 ¥"+c.get("fee")+"。";
        if ("到店自提".equals(c.get("fulfilment")) && query.matches(".*(送|多久|取货|提货|到哪).*")) {
            text+="这单选择了到店自提。";
            if (List.of("待接单","备货中").contains(c.get("state"))) text+="请等订单变成待自提后再前往门店。";
        } else if ("配送中".equals(c.get("state"))) text+="暂无可核实的预计送达时间。";
        if (c.containsKey("point")) text+="自提点为"+c.get("point")+"，请在订单详情查看自提码。";
        if (query.matches(".*(退款|售后).*") && Boolean.TRUE.equals(c.get("paid")))
            text+="订单原实付 ¥"+c.get("amount")+"。";
        if (!refunds.isEmpty()) text+="最近一次"+refunds.get(0)+"。";
        else if (query.contains("退款")) text+="暂未查到退款申请。";
        if (refunds.isEmpty() && Boolean.TRUE.equals(c.get("refundable")) && query.matches(".*(整单退款|全额退款|申请退款|申请售后|查询此订单售后).*")) text+="如需全额退款，可前往订单详情确认申请 ¥"+c.get("amount")+"，提交后由商家审核。";
        c.put("select",false);
        return new Answer(text,cards);
    }

    static int number(String n) {
        if (n.equals("两")) return 2;
        int i="一二三四五六七八九十".indexOf(n);
        return i<0?Integer.parseInt(n):i+1;
    }

    private Answer clarify(String text,Selection selection) {
        return new Answer(text,List.of(),selection==null?null:selection.encode());
    }

    private Answer products(String q,Long productId,Long skuId,int count,BigDecimal budget,Selection prior) {
        var terms=PRODUCT_TERM.matcher(q);
        String term=terms.find()?terms.group():"";
        if (terms.find()) return new Answer("请一次指定一种商品，以便按预算和库存筛选。");
        boolean snack=Set.of("零食","小吃","坚果","果干").contains(term);
        String preference=q.contains("甜")?"甜":q.contains("酸")?"酸":"";
        if (q.matches(".*(不要|不想买|别推荐|不甜|不酸|不含|过敏|除了).*"))
            return new Answer("暂时无法可靠筛选排除条件，请联系店员确认。");
        var items=db.query("""
                SELECT p.id,p.name,p.main_image,s.id sku,s.spec_name,s.price FROM product p
                JOIN product_sku s ON p.id=s.product_id
                LEFT JOIN category c ON c.id=p.category_id
                LEFT JOIN category parent ON parent.id=c.parent_id
                WHERE p.status=1 AND s.status=1 AND s.stock>=?
                AND (c.id IS NULL OR c.status=1) AND (parent.id IS NULL OR parent.status=1)
                AND (? IS NULL OR p.id=?) AND (? IS NULL OR s.id=?)
                AND (LOCATE(?,p.name)>0 OR (? AND LOCATE(?,CONCAT_WS(' ',c.name,parent.name))>0))
                AND LOCATE(?,CONCAT_WS(' ',p.name,p.subtitle,s.spec_name))>0
                ORDER BY s.price,s.id LIMIT 3
                """,(r,i)-> {
            Map<String,Object> card=new LinkedHashMap<>();
            card.put("kind","sku");
            card.put("productId",r.getLong("id"));
            card.put("skuId",r.getLong("sku"));
            card.put("title",r.getString("name"));
            card.put("image",r.getString("main_image"));
            card.put("spec",r.getString("spec_name"));
            card.put("price",r.getBigDecimal("price").toPlainString());
            card.put("quantity",count);
            card.put("subtotal",r.getBigDecimal("price").multiply(BigDecimal.valueOf(count)).toPlainString());
            return card;
        },count,productId,productId,skuId,skuId,term,snack,term,preference);
        // Same quantity for all rows, so ordering by price also orders their subtotals.
        BigDecimal cheapest=items.isEmpty()?null:new BigDecimal(items.get(0).get("subtotal").toString());
        if (budget.signum()>=0)
            items.removeIf(item->new BigDecimal(item.get("subtotal").toString()).compareTo(budget)>0);
        var ids=items.stream().map(item->(Long)item.get("skuId")).toList();
        if (skuId!=null && prior!=null) ids=prior.options();
        var selection=new Selection(term,preference,productId,skuId,count,budget,ids);
        String conditions=count+" 份"+(budget.signum()<0?"":"，总预算 ¥"+budget.toPlainString());
        if (items.isEmpty()) {
            if (cheapest!=null) {
                String label=skuId==null?"符合其他条件的商品最低小计":"这款商品小计";
                return clarify("按 "+conditions+" 计算，"+label+"为 ¥"+cheapest.toPlainString()
                        +"，超出 ¥"+cheapest.subtract(budget).toPlainString()+"。可以减少份数或调整预算。",selection);
            }
            String reason=snack?"没找到符合条件的在售"+term+"。":"当前没有符合条件的在售库存，可能已售罄、下架或库存不足。";
            return clarify(reason+"需要 "+count+" 份，可以调整份数或换种商品。",selection);
        }
        return new Answer("以下规格当前有货，按 "+conditions+" 筛选。优惠与配送费以结算为准。",items,selection.encode());
    }

    private Answer delivery() {
        var rows=db.query("SELECT base_fee,free_amount,min_order_amount FROM delivery_setting ORDER BY id LIMIT 1",
                (r,i)->"基础配送费 ¥"+r.getBigDecimal(1)+"。"
                        +(r.getBigDecimal(2).signum()>0?"商品金额满 ¥"+r.getBigDecimal(2)+" 免配送费。":"")
                        +(r.getBigDecimal(3).signum()>0?"起送金额 ¥"+r.getBigDecimal(3)+"。":"")
                        +"也可以选择门店自提，发送「自提点」查看。");
        return new Answer(rows.isEmpty()?"暂未配置配送信息，请联系店员。":rows.get(0));
    }

    private Answer pickup() {
        var rows=db.query("SELECT name,address FROM pickup_point WHERE status=1 ORDER BY sort,id LIMIT 5",
                (r,i)->r.getString(1)+" · "+r.getString(2));
        return new Answer(rows.isEmpty()?"暂无可用自提点。":"可选自提点（更多请见结算页）\n"+String.join("\n",rows));
    }

    private Answer shop() {
        var rows=db.query("SELECT is_open,business_hours,support_phone FROM shop ORDER BY id LIMIT 1",
                (r,i)->(r.getInt(1)==1?"店铺当前营业。":"店铺当前休息。")
                        +(r.getString(2)==null || r.getString(2).isBlank()?"暂未提供具体营业时间，请联系店员确认。":"营业时间 "+r.getString(2)+"。")
                        +(r.getString(3)==null?"":" 客服电话 "+r.getString(3)));
        return new Answer(rows.isEmpty()?"暂无门店配置，请转人工咨询。":rows.get(0));
    }
}
