package com.xianguoji.server.module.chat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.chat.dto.ChatSendDto;
import com.xianguoji.server.module.chat.entity.ChatMessage;
import com.xianguoji.server.module.chat.mapper.ChatMessageMapper;
import com.xianguoji.server.module.chat.service.ChatService;
import com.xianguoji.server.module.chat.vo.ChatMessageVO;
import com.xianguoji.server.module.chat.vo.ChatUserVO;
import com.xianguoji.server.module.catalog.entity.Product;
import com.xianguoji.server.module.catalog.entity.ProductSku;
import com.xianguoji.server.module.catalog.mapper.ProductMapper;
import com.xianguoji.server.module.catalog.mapper.ProductSkuMapper;
import com.xianguoji.server.module.message.entity.Message;
import com.xianguoji.server.module.message.mapper.MessageMapper;
import com.xianguoji.server.module.staff.entity.Staff;
import com.xianguoji.server.module.staff.mapper.StaffMapper;
import com.xianguoji.server.module.user.entity.User;
import com.xianguoji.server.module.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xianguoji.server.module.chat.service.ChatRollout;
import com.xianguoji.server.module.chat.service.SupportDesk;
import com.xianguoji.server.module.chat.service.SupportDesk.Session;
import com.xianguoji.server.module.chat.service.SupportDesk.Change;
import com.xianguoji.server.module.chat.service.SupportRules;
import com.xianguoji.server.module.chat.service.SupportAgent;
import com.xianguoji.server.module.chat.service.AgentActions;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private final ChatMessageMapper chatMessageMapper;
    private final ProductMapper productMapper;
    private final ProductSkuMapper productSkuMapper;
    private final UserMapper userMapper;
    private final StaffMapper staffMapper;
    private final MessageMapper messageMapper;

    private final SupportDesk desk;
    private final SupportRules rules;
    private final SupportAgent agent;
    private final AgentActions actions;
    private final ChatRollout rollout;
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override
    @Transactional
    public ChatMessageVO sendMessage(Long uid, ChatSendDto dto) {
        ChatMessage msg = message(uid,dto,null);
        var s = desk.current(uid,true);
        var previous = existing(msg);
        if (previous != null) return previous;
        if (dto.getVersion()!=null && dto.getVersion()!=s.version())
            throw new BizException(ResultCode.CONFLICT,"接待状态已变化，请确认后重新发送");
        if (dto.getReplyToId()!=null && (!"AI_ACTIVE".equals(s.state()) || !desk.latestAnswer(uid,dto.getReplyToId())))
            throw new BizException(ResultCode.CONFLICT,"对话已更新，请查看最新回复");
        if (dto.getConfirmAction()!=null || dto.getActionInput()!=null || dto.getActionItemId()!=null) {
            if (dto.getConfirmAction()==null || dto.getReplyToId()==null || dto.getVersion()==null ||
                    dto.getClientMessageId()==null || dto.getOrderNo()!=null || dto.getProductId()!=null ||
                    dto.getSkuId()!=null || dto.getImages()!=null ||
                    !"text".equals(dto.getMsgType()) || rollout.manual())
                throw error("请重新打开最新的操作卡片");
            var result=actions.confirm(uid,dto,desk.pendingQuestion(uid,s.version()));
            msg.setContent(switch(dto.getConfirmAction()) {
                case "INVOICE" -> "确认提交开票申请";
                case "PICKUP_CHANGE" -> "确认提交自提改约";
                default -> "确认提交部分退款申请";
            });
            append(msg,s);
            agent.trace(msg.getId(),dto.getConfirmAction(),"SUBMITTED");
            automatic(uid,s,"ASSISTANT",result);
            return single(msg);
        }
        if ("CLOSED".equals(s.state())) s = desk.change(uid,s,new Change("open",s.version(),null),null,null);
        rules.bindOrder(uid,dto.getOrderNo());
        if (dto.getSkuId()!=null && dto.getProductId()==null) throw error("商品ID不能为空");
        if (dto.getProductId()!=null) {
            var p = productMapper.selectById(dto.getProductId());
            if (p==null || !Integer.valueOf(1).equals(p.getStatus())) throw new BizException(ResultCode.PRODUCT_OFF_SHELF);
            if (dto.getSkuId()!=null) {
                var sku = productSkuMapper.selectById(dto.getSkuId());
                if (sku==null || !p.getId().equals(sku.getProductId()) || !Integer.valueOf(1).equals(sku.getStatus()))
                    throw new BizException(ResultCode.PRODUCT_OFF_SHELF);
                if ("text".equals(msg.getMsgType())) {
                    String detail="【"+p.getName()+" · "+sku.getSpecName()+"】";
                    if (detail.length()+msg.getContent().length()>2000) throw error("商品咨询内容过长");
                    msg.setContent(detail+msg.getContent());
                }
            }
        }
        String confirmation=null;
        if ("AI_ACTIVE".equals(s.state()) && "text".equals(dto.getMsgType()) && dto.getProductId()==null && dto.getOrderNo()==null
                && dto.getContent().trim().matches("(好|好的|是|是的|需要|可以|确认|同意|要|行|帮我申请|转吧|不用|不用了|暂时不用|不要|不了)[！!。]*")) {
            confirmation=confirmedRequest(desk.pendingQuestion(uid,s.version()));
        }
        append(msg,s);
        if ("AI_ACTIVE".equals(s.state()) && rollout.manual()) {
            transition(uid,s,new Change("handoff",s.version(),null),"人工接待模式",null);
            return single(msg);
        }
        if ("AI_ACTIVE".equals(s.state()) && "text".equals(dto.getMsgType())) {
            if (confirmation!=null && dto.getContent().contains("不")) {
                automatic(uid,s,"ASSISTANT",new SupportRules.Answer("好的，我会继续为你解答。"));
                return single(msg);
            }
            String reason = SupportRules.handoffReason(confirmation==null ? dto.getContent() : confirmation);
            if (reason!=null) {
                transition(uid,s,new Change("handoff",s.version(),null),reason,null);
            } else {
                var guide=agent.guidance(dto.getContent());
                if (guide!=null) {
                    agent.record(msg.getId(),List.of(),guide);
                    automatic(uid,s,"ASSISTANT",guide);
                    return single(msg);
                }
                var tasks=SupportAgent.plan(dto.getContent());
                if (dto.getProductId()==null && rollout.planEnabled() && SupportAgent.needsPlanner(dto.getContent(),tasks)
                        && rollout.defer(uid,s.version(),msg.getId(),dto.getContent())) return single(msg);
                var answer = agent.run(uid,s,dto,tasks);
                agent.record(msg.getId(),tasks,answer);
                if (answer==SupportRules.UNKNOWN && dto.getProductId()==null && rollout.defer(uid,s.version(),msg.getId(),dto.getContent()))
                    return single(msg);
                if (answer!=null) automatic(uid,s,"ASSISTANT",answer);
            }
        }
        if ("AI_ACTIVE".equals(s.state()) && "image".equals(dto.getMsgType())) {
            automatic(uid,s,"ASSISTANT",SupportRules.offer(
                    "图片已收到，我无法直接判断图片内容。需要我申请人工客服查看吗？","请帮我申请人工客服查看图片"));
        }
        return single(msg);
    }

    @Override
    @Transactional
    public ChatMessageVO replyMessage(Long uid, ChatSendDto dto) {
        long sid = desk.staff();
        ChatMessage msg = message(uid,dto,sid);
        var s = desk.current(uid,true);
        var previous = existing(msg);
        if (previous!=null) return previous;
        // Only pre-migration threads with no session history permit legacy first replies.
        if ("AI_ACTIVE".equals(s.state()) && s.version()==0 && dto.getVersion()==null && dto.getClientMessageId()==null
                && desk.isLegacy(uid)) {
            s = desk.change(uid,s,new Change("handoff",0L,null),"历史咨询",null);
            s = desk.change(uid,s,new Change("claim",s.version(),null),null,sid);
        }
        if (!"HUMAN_ACTIVE".equals(s.state()) || !Objects.equals(s.staffId(),sid)
                || (dto.getVersion()!=null && dto.getVersion()!=s.version()))
            throw new BizException(ResultCode.CONFLICT,"请先接待该用户，或刷新接待状态");
        append(msg,s);
        Message notification = new Message();
        notification.setUserId(uid);
        notification.setType(6);
        notification.setChatMessageId(msg.getId());
        notification.setTitle("客服回复");
        notification.setContent(msg.getContent().substring(0,Math.min(300,msg.getContent().length())));
        notification.setLinkUrl("/pagesC/chat/index");
        notification.setIsRead(0);
        messageMapper.insert(notification);
        return single(msg);
    }

    private ChatMessage message(Long uid, ChatSendDto dto, Long sid) {
        ChatMessage msg=new ChatMessage();
        msg.setUserId(uid);
        msg.setSenderType(sid==null?0:1);
        msg.setStaffId(sid);
        msg.setActorKind(sid==null?"BUYER":"STAFF");
        msg.setMsgType(dto.getMsgType());
        msg.setProductId(dto.getProductId());
        msg.setClientId(dto.getClientMessageId());
        if (dto.getClientMessageId()!=null) msg.setRequestHash(fingerprint(dto));
        switch (dto.getMsgType()) {
            case "text" -> {
                if (dto.getContent()==null || dto.getContent().isBlank()) throw error("消息内容不能为空");
                msg.setContent(dto.getContent().trim());
            }
            case "product" -> {
                if (dto.getProductId()==null || sid!=null) throw error("商品ID不能为空");
                msg.setContent("商品咨询");
            }
            case "image" -> {
                if (dto.getImages()==null || dto.getImages().isEmpty() || dto.getImages().size()>9
                        || dto.getImages().stream().anyMatch(url->url==null || !url.matches("chat:[0-9a-f-]{36}"))) throw error("请使用已上传的图片");
                msg.setImages(dto.getImages());
                msg.setContent("[图片]");
            }
            default -> throw error("不支持的消息类型");
        }
        return msg;
    }

    private String confirmedRequest(String cards) {
        if (cards==null) return null;
        try {
            var card=JSON.readTree(cards).path(0);
            if (card.path("confirm").asBoolean() && "requestStaff".equals(card.path("kind").asText()))
                return card.path("request").asText();
            return null;
        } catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    private BizException error(String text) { return new BizException(ResultCode.BIZ_ERROR,text); }

    private String fingerprint(ChatSendDto dto) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(JSON.writeValueAsBytes(dto)));
        } catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    private ChatMessageVO existing(ChatMessage msg) {
        if (msg.getClientId()==null) return null;
        var previous=chatMessageMapper.selectOne(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getUserId,msg.getUserId()).eq(ChatMessage::getSenderType,msg.getSenderType())
                .eq(ChatMessage::getClientId,msg.getClientId()));
        if (previous==null) return null;
        if (!Objects.equals(previous.getRequestHash(),msg.getRequestHash()) || !Objects.equals(previous.getStaffId(),msg.getStaffId()))
            throw new BizException(ResultCode.CONFLICT,"消息编号已使用");
        return single(previous);
    }

    private void append(ChatMessage msg, Session s) {
        append(msg,s,null);
    }

    private void append(ChatMessage msg, Session s,String recommendations) {
        msg.setSessionVersion(s.version());
        msg.setIsRead(0);
        chatMessageMapper.insert(msg);
        if (msg.getImages()!=null) desk.attach(msg.getUserId(),msg.getStaffId(),msg.getId(),msg.getImages());
        desk.last(msg.getUserId(),msg.getId(),recommendations);
    }

    public void finishPlan(long uid,Session s,long mid,String text,List<SupportAgent.Tool> tasks,SupportRules.Answer cited) {
        var dto=new ChatSendDto();
        dto.setContent(text);
        var answer=cited!=null?cited:agent.run(uid,s,dto,tasks);
        agent.record(mid,tasks,answer);
        automatic(uid,s,"ASSISTANT",answer);
    }

    public void finishInference(long uid, Session s, String question, boolean manual) {
        if (manual) {
            transition(uid,s,new Change("handoff",s.version(),null),"人工接待模式",null);
            return;
        }
        ChatSendDto dto=new ChatSendDto();
        dto.setContent(question);
        automatic(uid,s,"ASSISTANT",question.isBlank()?SupportRules.UNKNOWN:rules.answer(uid,s,dto));
    }

    private void automatic(long uid, Session s, String actor, SupportRules.Answer answer) {
        if (answer==SupportRules.UNKNOWN && desk.previousMiss(uid,s.version())) answer=SupportRules.REPEATED;
        ChatMessage msg=new ChatMessage();
        msg.setUserId(uid);
        msg.setSenderType(1);
        msg.setActorKind(actor);
        msg.setMsgType("text");
        msg.setContent(answer.text());
        try {
            if (!answer.cards().isEmpty()) msg.setCards(JSON.writeValueAsString(answer.cards()));
        } catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
        append(msg,s,answer.recommendations());
    }

    @Override
    @Transactional
    public String staffChange(Long uid, Change change) {
        long sid=desk.staff();
        if (change.action()==null || !List.of("claim","transfer","requeue","close").contains(change.action()))
            throw new BizException(ResultCode.PARAM_ERROR);
        return transition(uid,desk.current(uid,true),change,null,sid);
    }

    private String transition(Long uid, Session s, Change change, String reason, Long sid) {
        Session next=desk.change(uid,s,change,reason,sid);
        if (s.version()!=next.version()) {
            String text=switch(next.state()) {
                case "QUEUED" -> "requeue".equals(change.action())
                        ? "店员已将本次咨询交回队列，正在等待其他店员接待。"
                        : "人工接待模式".equals(reason) ? "留言已收到，请等待店员接待。"
                        : "人工客服申请已提交。店员可以查看之前的对话，不用重复说明。";
                case "HUMAN_ACTIVE" -> "transfer".equals(change.action())
                        ? "另一位店员已接手本次咨询。" : "店员已接待，接下来由人工客服为你解答。";
                case "CLOSED" -> "本次人工服务已结束。发送新问题可重新咨询。";
                default -> throw new IllegalStateException("未知接待状态");
            };
            boolean requested="handoff".equals(change.action()) && !"人工接待模式".equals(reason);
            automatic(uid,next,requested?"ASSISTANT":"SYSTEM",new SupportRules.Answer(text));
        }
        return next.state();
    }

    @Override
    public PageVO<ChatMessageVO> getMessagePage(Long uid, Integer page, Integer size) {
        return history(uid,page,size,null,null,false);
    }

    @Override
    public PageVO<ChatMessageVO> getAdminMessagePage(Long uid, Integer page, Integer size) {
        return history(uid,page,size,null,null,true);
    }

    @Override
    public PageVO<ChatMessageVO> history(Long uid,int page,int size,Long before,Long after,boolean admin) {
        if (admin) desk.staff();
        if (before!=null && after!=null || page<1 || size<1 || size>200) throw new BizException(ResultCode.PARAM_ERROR);
        var query=new LambdaQueryWrapper<ChatMessage>().eq(ChatMessage::getUserId,uid)
                .lt(before!=null,ChatMessage::getId,before).gt(after!=null,ChatMessage::getId,after)
                .orderBy(true,after!=null,ChatMessage::getId);
        Page<ChatMessage> p=chatMessageMapper.selectPage(new Page<>(page,size),query);
        var records=new ArrayList<>(p.getRecords());
        if (after==null) Collections.reverse(records);
        if (records.isEmpty()) return new PageVO<>(p.getTotal(),List.of(),page,size);
        var user=userMapper.selectById(uid);
        var staffIds=records.stream().map(this::senderId).filter(Objects::nonNull).distinct().toList();
        Map<Long,String> avatars=new HashMap<>();
        if (!staffIds.isEmpty()) staffMapper.selectBatchIds(staffIds).forEach(a->avatars.put(a.getId(),a.getAvatar()));
        var ids=records.stream().map(ChatMessage::getProductId).filter(Objects::nonNull).distinct().toList();
        Map<Long,Product> products=new HashMap<>();
        Map<Long,ProductSku> skus=new HashMap<>();
        if (!ids.isEmpty()) {
            productMapper.selectBatchIds(ids).forEach(p1->products.put(p1.getId(),p1));
            productSkuMapper.selectList(new LambdaQueryWrapper<ProductSku>().in(ProductSku::getProductId,ids)
                    .eq(ProductSku::getIsDefault,1)).forEach(a->skus.put(a.getProductId(),a));
        }
        var list=records.stream().map(msg->view(msg,msg.getSenderType()==0 && user!=null?user.getAvatar():avatars.get(senderId(msg)),
                products.get(msg.getProductId()),skus.get(msg.getProductId()))).toList();
        return new PageVO<>(p.getTotal(),list,page,size);
    }

    @Override
    public PageVO<ChatUserVO> getChatUserPage(Integer page, Integer size) {
        return desk.users(page,size,"all","");
    }

    @Override
    @Transactional
    public void read(Long uid,List<Long> ids,boolean admin) {
        if (ids==null || ids.isEmpty() || ids.size()>200 || ids.stream().anyMatch(Objects::isNull)) throw new BizException(ResultCode.PARAM_ERROR);
        if (admin) {
            long sid=desk.staff();
            var s=desk.current(uid,true);
            if (!Objects.equals(s.staffId(),sid)) throw new BizException(ResultCode.ACCESS_DENIED);
        }
        chatMessageMapper.update(null,new LambdaUpdateWrapper<ChatMessage>().eq(ChatMessage::getUserId,uid)
                .eq(ChatMessage::getSenderType,admin?0:1).in(ChatMessage::getId,ids).eq(ChatMessage::getIsRead,0)
                .set(ChatMessage::getIsRead,1));
        if (!admin) messageMapper.update(null,new LambdaUpdateWrapper<Message>().eq(Message::getUserId,uid)
                .eq(Message::getType,6).in(Message::getChatMessageId,ids).set(Message::getIsRead,1));
    }
    @Override
    public int getUnreadCount(Long uid) {
        return Math.toIntExact(chatMessageMapper.selectCount(
                new LambdaQueryWrapper<ChatMessage>()
                        .eq(ChatMessage::getUserId, uid)
                        .eq(ChatMessage::getSenderType, 1)
                        .eq(ChatMessage::getIsRead, 0)));
    }

    @Override
    @Transactional
    public void markAllRead(Long uid) {
        chatMessageMapper.update(null, new LambdaUpdateWrapper<ChatMessage>()
                .eq(ChatMessage::getUserId, uid)
                .eq(ChatMessage::getSenderType, 1)
                .eq(ChatMessage::getIsRead, 0)
                .set(ChatMessage::getIsRead, 1));
        messageMapper.update(null, new LambdaUpdateWrapper<Message>()
                .eq(Message::getUserId, uid)
                .eq(Message::getType, 6)
                .eq(Message::getIsRead, 0)
                .set(Message::getIsRead, 1));
    }


    private Long senderId(ChatMessage msg) {
        if (msg.getSenderType()==0) return null;
        return msg.getActorKind()==null?msg.getCreateBy():msg.getStaffId();
    }

    private ChatMessageVO single(ChatMessage msg) {
        User user=msg.getSenderType()==0?userMapper.selectById(msg.getUserId()):null;
        Staff staff=senderId(msg)==null?null:staffMapper.selectById(senderId(msg));
        Product p=msg.getProductId()==null?null:productMapper.selectById(msg.getProductId());
        ProductSku sku=p==null?null:productSkuMapper.selectOne(new LambdaQueryWrapper<ProductSku>()
                .eq(ProductSku::getProductId,p.getId()).eq(ProductSku::getIsDefault,1).last("LIMIT 1"));
        return view(msg,user!=null?user.getAvatar():staff!=null?staff.getAvatar():null,p,sku);
    }

    private ChatMessageVO view(ChatMessage msg,String senderAvatar,Product product,ProductSku defaultSku) {
        ChatMessageVO.ChatMessageVOBuilder builder = ChatMessageVO.builder()
                .id(msg.getId())
                .senderType(msg.getSenderType())
                .msgType(msg.getMsgType())
                .content(msg.getContent())
                .images(msg.getImages())
                .isRead(msg.getIsRead())
                .senderAvatar(senderAvatar)
                .createdAt(msg.getCreatedAt());

        builder.actorKind(msg.getActorKind()==null?(msg.getSenderType()==0?"BUYER":"STAFF"):msg.getActorKind());
        if (msg.getCards()!=null) {
            try { builder.cards(JSON.readValue(msg.getCards(),new TypeReference<>() {})); }
            catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
        }
        if (product!=null) {
                String price = defaultSku != null ? defaultSku.getPrice().toPlainString() : product.getMinPrice().toPlainString();
                String specName = defaultSku != null ? defaultSku.getSpecName() : "";

                builder.productCard(ChatMessageVO.ProductCardVO.builder()
                        .productId(product.getId())
                        .name(product.getName())
                        .mainImage(product.getMainImage())
                        .price(price)
                        .specName(specName)
                        .build());
        }

        return builder.build();
    }
}
