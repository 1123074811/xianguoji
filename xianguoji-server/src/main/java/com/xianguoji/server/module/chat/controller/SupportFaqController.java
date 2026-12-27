package com.xianguoji.server.module.chat.controller;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.result.ResultCode;
import com.xianguoji.server.module.chat.service.SupportDesk;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/chat/faq")
@AdminRequired(roles={"admin","owner"})
@RequiredArgsConstructor
public class SupportFaqController {
    private final JdbcTemplate db;
    private final SupportDesk desk;

    public record Draft(@NotBlank @Size(max=120) String question, @Size(max=255) String aliases,
                        @NotBlank @Size(max=1000) String answer, @NotBlank @Size(max=150) String source,
                        LocalDate validUntil) {}

    @GetMapping
    public R<List<Map<String,Object>>> list() {
        desk.staff();
        return R.ok(db.queryForList("""
                SELECT id,question,aliases,answer,source,status,version,valid_until AS validUntil,
                IF(valid_until<CURRENT_DATE,1,0) expired FROM support_faq ORDER BY id DESC"""));
    }

    @PostMapping
    public R<Void> draft(@Valid @RequestBody Draft d) {
        db.update("INSERT INTO support_faq(question,aliases,answer,source,valid_until,author_id) VALUES (?,?,?,?,?,?)",
                d.question().trim(),d.aliases()==null?"":d.aliases(),d.answer().trim(),d.source(),d.validUntil(),desk.staff());
        return R.ok();
    }

    @PostMapping("/{id}/{action}")
    public R<Void> review(@PathVariable long id, @PathVariable String action,@RequestParam int version) {
        long sid = desk.staff();
        int updated = switch (action) {
            case "publish" -> db.update("""
                    UPDATE support_faq SET status='PUBLISHED',reviewer_id=?,version=version+1
                    WHERE id=? AND version=? AND status='DRAFT' AND (valid_until IS NULL OR valid_until>=CURRENT_DATE)
                    """,sid,id,version);
            case "withdraw" -> db.update("""
                    UPDATE support_faq SET status='WITHDRAWN',reviewer_id=?,version=version+1
                    WHERE id=? AND version=? AND status<>'WITHDRAWN'
                    """,sid,id,version);
            default -> throw new BizException(ResultCode.PARAM_ERROR);
        };
        if (updated!=1) throw new BizException(ResultCode.CONFLICT,"条目已过期或状态已改变，请刷新");
        return R.ok();
    }
}
