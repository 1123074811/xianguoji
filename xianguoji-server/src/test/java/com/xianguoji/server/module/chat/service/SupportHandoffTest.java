package com.xianguoji.server.module.chat.service;

import com.xianguoji.server.module.chat.dto.ChatSendDto;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SupportHandoffTest {
    private final SupportRules rules=new SupportRules(null);

    private SupportRules.Answer answer(String q) {
        ChatSendDto dto=new ChatSendDto();
        dto.setContent(q);
        return rules.answer(1,null,dto);
    }

    @Test void explicitRequests() {
        for (String q:new String[]{"转人工","麻烦帮我找个店员","帮我接通人工客服","我需要真人客服",
                "我想找人工","人工客服","申请人工服务","请给我转接一位人工客服","联系店员","呼叫人工客服"})
            assertNotNull(SupportRules.handoffReason(q),q);
    }

    @Test void noImplicitAssignment() {
        for (String q:new String[]{"人工客服几点上班","怎么转人工？","有人工客服吗","你是人工客服吗",
                "人工采摘的苹果","如何联系店员","坏了","我要投诉","只退一盒","没解决","转人工要多久","需要人工费吗","上次找客服没人回","如果转人工会怎么样","已经申请人工客服了"})
            assertNull(SupportRules.handoffReason(q),q);
    }

    @Test void explicitRefusalOverridesComplaint() {
        for (String q:new String[]{"不要转人工","不用给我转接人工客服","先不申请人工客服","别帮我找店员",
                "我不需要人工","不用人工了，苹果坏了","不要再帮我转人工","不转人工","我不想要人工客服","不希望转人工"}){
            assertNull(SupportRules.handoffReason(q),q);
            assertTrue(answer(q).cards().isEmpty(),q);
        }
    }

    @Test void acknowledgementKeepsChatOpenAndOnlyExplicitMissOffersStaff() {
        for (String text:new String[]{"谢谢","好的，谢谢！","明白了","已解决","谢谢，解决了","有帮助"}) {
            assertTrue(answer(text).cards().isEmpty(),text);
            assertNull(SupportRules.handoffReason(text));
        }
        for (String text:new String[]{"谢谢，没解决","没帮助","没能解决","未解决","答错了","还是不行"}) {
            assertEquals("requestStaff",answer(text).cards().get(0).get("kind"),text);
            assertNull(SupportRules.handoffReason(text));
        }
        assertFalse(SupportRules.UNKNOWN.cards().get(0).containsKey("confirm"));
        assertEquals(true,SupportRules.REPEATED.cards().get(0).get("confirm"));
    }

    @Test void selectionConvertsOldReferencesWithoutReordering() {
        var prior=SupportRules.Selection.read("43:2:35.50,72:2:35.50");
        assertEquals(java.util.List.of(43L,72L),prior.options());
        assertEquals(2,prior.count());
        assertEquals("35.50",prior.budget().toPlainString());
        assertEquals(prior,SupportRules.Selection.read(prior.encode()));
        assertNull(SupportRules.Selection.read("bad"));
    }

    @Test void quantityAndBudgetQuestionsDoNotGuessMissingContext() {
        var dto=new ChatSendDto();
        var empty=new SupportDesk.Session("AI_ACTIVE",0,null,null,null);
        var prior=new SupportDesk.Session("AI_ACTIVE",0,null,null,"43:2:35.50,72:2:35.50");
        for (String text:new String[]{"那两盒呢","第一款改成三盒","预算改到25元"}) {
            dto.setContent(text);
            assertTrue(rules.answer(1,empty,dto).text().contains("哪种商品"));
        }
        for (String text:new String[]{"第一款改成0盒","第一款改成1.5盒","第二个每盒8元","第四个呢","第一款改成十二盒","第一款10元到20元"}) {
            dto.setContent(text);
            var reply=rules.answer(1,prior,dto);
            assertTrue(reply.cards().isEmpty(),text);
            assertNotNull(reply.recommendations(),text);
        }
    }

    @Test void confirmationIsAConversationMessage() {
        for (String q:new String[]{"怎么联系人工客服？","人工客服几点上班","坏了，只退一盒","还是不行"}) {
            var offer=answer(q).cards().get(0);
            assertEquals("requestStaff",offer.get("kind"));
            assertNotNull(SupportRules.handoffReason((String)offer.get("request")));
        }
    }
}
