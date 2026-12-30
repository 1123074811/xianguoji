-- Local buyer knowledge, authored from verified application behavior. No third-party policy text copied.
-- Reference structure: https://github.com/woocommerce/woocommerce/blob/trunk/plugins/woocommerce/includes/class-wc-install.php
-- https://guide.openfoodnetwork.org/basic-features/orders/refunds-and-adjusting-payments
-- https://www.samr.gov.cn/zw/zfxxgk/fdzdgknr/fgs/art/2023/art_0a323e046fba43f0b6e9e977f1e8d5fc.html
-- System author 0. A withdrawn, expired or merchant-managed question must never be republished on restart.
SET NAMES utf8mb4;
INSERT INTO support_faq(question,aliases,answer,source,status,version,author_id)
SELECT seed.question,seed.aliases,seed.answer,seed.source,'PUBLISHED',1,0
FROM (
    SELECT '生鲜支持七天无理由退货吗' AS question, '生鲜可以无理由退货吗,水果能七天无理由退货吗,七天无理由退货' AS aliases, '网购鲜活易腐商品不适用法定七日无理由退货。其他商品需按实际品类和适用规则判断。收到坏果、破损或商品不符仍可申请售后，不受这项例外限制。' AS answer, '《消费者权益保护法》第24、25条' AS source
    UNION ALL
    SELECT '收到坏果或破损怎么办' AS question, '水果坏了怎么办,草莓压坏了怎么办,收到烂果怎么办' AS aliases, '很抱歉收到的商品有问题。建议拍下商品整体、受损处和包装，说明受影响的数量。在订单详情点「申请售后」，也可以请店员协助核实。没有照片也可以先反馈。' AS answer, '《消费者权益保护法》第24条 · 订单售后' AS source
    UNION ALL
    SELECT '少发或发错商品怎么办' AS question, '漏发怎么办,少件怎么办,收到的商品不对' AS aliases, '请对照订单明细核对品种、规格和数量，保留包装及已收到商品的照片。订单完成后可在「申请售后」里选择对应商品申请补发或换货。未完成的订单可先请店员核实。' AS answer, '履约核对 · 订单售后与补换货' AS source
    UNION ALL
    SELECT '如何申请补发或换货' AS question, '如何申请补发,怎么换货,如何申请换货,能补发吗' AS aliases, '打开已完成订单，点「申请售后」，选择「补发」或「换货」，再选商品、数量并说明原因。可申请数量会扣除已占用的售后数量。换货请保留原商品，交付安排以店员回复为准。' AS answer, '补换货流程 · ReplacementController' AS source
    UNION ALL
    SELECT '部分退款怎么算' AS question, '部分退款怎么计算,退一件怎么算钱,退一件会退运费吗' AS aliases, '按件退款金额为所选商品单价 × 件数 ×（订单实付金额 − 配送费）÷ 订单商品总额，向下取到分。优惠按比例分摊，配送费不计入这项计算。提交后由商家审核，涉及质量问题的必要运费可另请店员核实。' AS answer, 'RefundPricing.partial · 《消费者权益保护法》第24条' AS source
    UNION ALL
    SELECT '退款被拒绝怎么办' AS question, '售后被驳回怎么办,怎么申请复核,退款申请被拒怎么办' AS aliases, '请在订单详情查看拒绝原因，点「补充凭证并申请复核」，补充问题描述和相关凭证，再提交申请。入口不可用时可申请人工客服核实。' AS answer, '订单详情 · 售后复核' AS source
    UNION ALL
    SELECT '售后需要哪些凭证' AS question, '售后需要拍照吗,退款需要什么资料,没有照片能反馈吗' AS aliases, '请说明涉及的商品、数量和遇到的问题。退款申请可附商品、包装或交付照片，最多 5 张。请遮挡手机号、详细地址和取货码，不要提供支付密码或短信验证码。' AS answer, '订单详情 · 退款凭证上传' AS source
    UNION ALL
    SELECT '在哪里查看退款记录' AS question, '退款记录在哪,怎么看退款记录,如何查看退款明细' AS aliases, '在「我的 → 支付、退款与发票」或对应订单详情查看记录。提交申请后需要商家审核，提交成功并不表示已退款。可以直接问我「查退款进度」。' AS answer, '账单与发票 · 订单退款记录' AS source
    UNION ALL
    SELECT '积分和成长值怎么算' AS question, '积分怎么算,成长值怎么算,退款后积分会变吗' AS aliases, '每笔已完成订单按实付金额扣除配送费和已退款金额后，每满 1 元累计 1 成长值及 1 积分。退款审核中该订单暂不计入，处理后重新计算。兑换会消耗积分，不扣成长值。' AS answer, '会员中心 · BuyerOperations.EARNED' AS source
    UNION ALL
    SELECT '自提需要带什么' AS question, '自提要出示什么,自提码在哪,怎么取货,如何自提' AS aliases, '请等订单显示「待自提」后，再到订单指定的自提点，在订单详情打开自提码，当面给店员核销。请勿把自提码发在聊天中。' AS answer, '自提订单 · 门店核销' AS source
    UNION ALL
    SELECT '自提时间可以改吗' AS question, '怎么申请自提改约,如何改约自提,自提能改时间吗' AS aliases, '「待自提」订单可在订单详情点「申请自提改约」，填写希望到店的日期和时间。也可以告诉我「我想改约自提」。安排以店员确认为准。' AS answer, '订单履约 · 自提改约' AS source
    UNION ALL
    SELECT '配送出现异常怎么办' AS question, '配送异常怎么反馈,配送超时怎么办,配送中联系不上骑手怎么办' AS aliases, '配送中可在订单详情点「反馈配送异常」，说明延误或交付问题，店员回复后查看处理结果。若商品有破损或缺失，也可直接申请人工客服。' AS answer, '订单履约 · 配送反馈' AS source
    UNION ALL
    SELECT '怎么申请发票' AS question, '开票需要什么,如何开票,发票申请入口在哪' AS aliases, '已完成且有实付金额的订单可在「我的 → 支付、退款与发票」申请开票，或告诉我「我要开发票」。请核对订单和抬头。提交的是开票申请，后续进度可在账单中查看。' AS answer, '账单与发票 · 开票申请' AS source
    UNION ALL
    SELECT '积分兑换的券在哪里' AS question, '兑换的优惠券在哪里,积分兑券有效期多久' AS aliases, '兑换成功后请在「积分商城 → 我的券包」查看。积分兑换的券有效期为 30 天，具体到期时间以券面为准。' AS answer, '积分商城 · 兑换记录与券包' AS source
    UNION ALL
    SELECT '优惠券为什么不能用' AS question, '优惠券用不了,为什么不能用券,为什么有券不能用' AS aliases, '请检查券是否已用或过期、金额是否达到门槛，以及商品是否在适用范围内。结算时可核对实际可用的券和抵扣金额。' AS answer, '订单结算 · CouponPolicy' AS source
    UNION ALL
    SELECT '如何申请售后' AS question, '售后入口在哪,怎么申请售后,在哪申请退款' AS aliases, '在「我的订单」打开对应订单，点「申请售后」。已完成的订单可按剩余可售后数量选择商品。若正在拼团、已有申请或看不到入口，可请店员核实。' AS answer, '订单详情 · 售后入口' AS source
) seed
WHERE NOT EXISTS (SELECT 1 FROM support_faq existing WHERE existing.question=seed.question);
