package com.xianguoji.server.module.chat.controller;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.module.chat.service.ChatRollout;
import com.xianguoji.server.module.chat.service.SupportDesk;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/chat/rollout")
@AdminRequired(roles={"admin","owner"})
@RequiredArgsConstructor
public class ChatRolloutController {
    private final ChatRollout rollout;
    private final SupportDesk desk;

    @GetMapping
    public R<Map<String,Object>> report() {
        return R.ok(rollout.report(desk.staff()));
    }

    @PostMapping
    @AdminRequired(roles={"owner"})
    public R<Void> configure(@RequestBody ChatRollout.Policy policy) {
        rollout.configure(policy,desk.staff());
        return R.ok();
    }
}
