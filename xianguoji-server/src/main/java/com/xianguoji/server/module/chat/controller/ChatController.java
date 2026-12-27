package com.xianguoji.server.module.chat.controller;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.annotation.LoginRequired;
import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.security.LoginContext;
import com.xianguoji.server.module.chat.dto.ChatSendDto;
import com.xianguoji.server.module.chat.service.ChatService;
import com.xianguoji.server.module.chat.vo.ChatMessageVO;
import com.xianguoji.server.module.chat.vo.ChatUserVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import com.xianguoji.server.module.chat.service.ChatRollout;
import com.xianguoji.server.module.chat.service.SupportDesk;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "在线客服")
@RestController
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final SupportDesk desk;
    private final ChatRollout rollout;

    private Long uid() {
        if (LoginContext.uid()==null) throw new BizException(ResultCode.ACCESS_DENIED);
        return LoginContext.uid();
    }

    @GetMapping("/api/u/chat/session")
    @LoginRequired
    public R<Map<String,Object>> session() {
        var s=desk.current(uid(),false);
        return R.ok(Map.of("state",s.state(),"version",s.version(),
                "manualOnly",rollout.manual(),"offline","QUEUED".equals(s.state()) && !desk.available()));
    }

    @PostMapping("/api/admin/chat/presence")
    @AdminRequired
    public R<Void> presence(@RequestParam boolean available) {
        desk.presence(available);
        return R.ok();
    }

    @PostMapping("/api/u/chat/session")
    @LoginRequired
    public R<String> userChange(@RequestBody SupportDesk.Change change) {
        uid();
        // Older clients posted session switches. Keep a clear error until they refresh.
        throw new BizException(ResultCode.ACCESS_DENIED,"请在对话里发送“申请人工客服”，由店员接待");
    }

    @PostMapping("/api/admin/chat/session")
    @AdminRequired
    public R<String> staffChange(@RequestParam Long userId,@RequestBody SupportDesk.Change change) {
        return R.ok(chatService.staffChange(userId,change));
    }

    @GetMapping("/api/admin/chat/agents")
    @AdminRequired
    public R<List<Map<String,Object>>> agents() {
        return R.ok(desk.agents());
    }

    @GetMapping("/api/u/chat/receipts")
    @LoginRequired
    public R<List<Long>> receipts(@RequestParam List<Long> ids) {
        return R.ok(desk.receipts(uid(),ids,false));
    }

    @GetMapping("/api/admin/chat/receipts")
    @AdminRequired
    public R<List<Long>> staffReceipts(@RequestParam Long userId,@RequestParam List<Long> ids) {
        return R.ok(desk.receipts(userId,ids,true));
    }

    @PutMapping("/api/u/chat/read")
    @LoginRequired
    public R<Void> read(@RequestBody List<Long> ids) {
        chatService.read(uid(),ids,false);
        return R.ok();
    }

    @PutMapping("/api/admin/chat/read")
    @AdminRequired
    public R<Void> staffRead(@RequestParam Long userId,@RequestBody List<Long> ids) {
        chatService.read(userId,ids,true);
        return R.ok();
    }


    @Operation(summary = "发送消息")
    @PostMapping("/api/u/chat/send")
    @LoginRequired
    public R<ChatMessageVO> sendMessage(@Valid @RequestBody ChatSendDto dto) {
        return R.ok(chatService.sendMessage(uid(), dto));
    }

    @Operation(summary = "聊天记录")
    @GetMapping("/api/u/chat/messages")
    @LoginRequired
    public R<PageVO<ChatMessageVO>> messagePage(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required=false) Long beforeId, @RequestParam(required=false) Long afterId) {
        if (beforeId!=null || afterId!=null)
            return R.ok(chatService.history(uid(),page,size,beforeId,afterId,false));
        return R.ok(chatService.getMessagePage(uid(), page, size));
    }

    @Operation(summary = "未读消息数")
    @GetMapping("/api/u/chat/unread-count")
    @LoginRequired
    public R<Integer> unreadCount() {
        return R.ok(chatService.getUnreadCount(uid()));
    }

    @Operation(summary = "全部已读")
    @PutMapping("/api/u/chat/read-all")
    @LoginRequired
    public R<Void> markAllRead() {
        chatService.markAllRead(uid());
        return R.ok();
    }

    // ---- 管理端 ----

    @Operation(summary = "聊天用户列表")
    @GetMapping("/api/admin/chat/users")
    @AdminRequired
    public R<PageVO<ChatUserVO>> chatUserPage(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(defaultValue="all") String filter,@RequestParam(defaultValue="") String keyword) {
        if (page<1 || size<1 || size>200 || keyword.length()>80) throw new BizException(ResultCode.PARAM_ERROR);
        if (!"all".equals(filter) || !keyword.isBlank()) return R.ok(desk.users(page,size,filter,keyword.trim()));
        return R.ok(chatService.getChatUserPage(page, size));
    }

    @Operation(summary = "管理端-聊天记录")
    @GetMapping("/api/admin/chat/messages")
    @AdminRequired
    public R<PageVO<ChatMessageVO>> adminMessagePage(
            @RequestParam Long userId,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required=false) Long beforeId, @RequestParam(required=false) Long afterId) {
        if (beforeId!=null || afterId!=null)
            return R.ok(chatService.history(userId,page,size,beforeId,afterId,true));
        return R.ok(chatService.getAdminMessagePage(userId, page, size));
    }

    @Operation(summary = "管理端-回复消息")
    @PostMapping("/api/admin/chat/reply")
    @AdminRequired
    public R<ChatMessageVO> replyMessage(@RequestParam Long userId,
                                          @Valid @RequestBody ChatSendDto dto) {
        return R.ok(chatService.replyMessage(userId, dto));
    }
}
