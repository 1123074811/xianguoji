package com.xianguoji.server.module.chat.controller;

import com.xianguoji.server.common.annotation.AdminRequired;
import com.xianguoji.server.common.annotation.LoginRequired;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.R;
import com.xianguoji.server.common.security.LoginContext;
import com.xianguoji.server.common.util.OssService;
import com.xianguoji.server.module.chat.service.SupportDesk;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

import static com.xianguoji.server.common.result.ResultCode.*;

/** Chat photos must not be served by the public storefront image handler. */
@RestController
@RequiredArgsConstructor
public class ChatAttachmentController {
    private final SupportDesk desk;
    private final JdbcTemplate db;
    private final OssService images;

    @LoginRequired
    @PostMapping("/api/u/chat/attachment")
    public R<String> upload(@RequestParam MultipartFile file) throws IOException {
        if (LoginContext.uid()==null) throw new BizException(ACCESS_DENIED);
        return store(LoginContext.uid(),null,file);
    }

    @AdminRequired
    @PostMapping("/api/admin/chat/attachment")
    public R<String> staffUpload(@RequestParam Long userId,@RequestParam MultipartFile file) throws IOException {
        long sid=desk.staff();
        if (!Objects.equals(sid,desk.current(userId,false).staffId())) throw new BizException(ACCESS_DENIED);
        return store(userId,sid,file);
    }

    private R<String> store(long uid,Long sid,MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize()>5*1024*1024) throw new BizException(PARAM_ERROR,"请上传不超过 5 MB 的图片");
        String mime=Objects.toString(file.getContentType(),"");
        String ext=switch(mime) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            case "image/gif" -> "gif";
            default -> throw new BizException(PARAM_ERROR,"请上传 JPG、PNG、WebP 或 GIF 图片");
        };
        images.validateImage(file,ext,mime);
        String id=UUID.randomUUID().toString();
        db.update("INSERT INTO chat_attachment(id,user_id,staff_id,mime,payload) VALUES (?,?,?,?,?)",
                id,uid,sid,mime,file.getBytes());
        return R.ok("chat:"+id);
    }

    @LoginRequired
    @GetMapping("/api/u/chat/attachment/{id}")
    public R<String> download(@PathVariable String id) {
        if (LoginContext.uid()==null) throw new BizException(ACCESS_DENIED);
        return load(LoginContext.uid(),null,id);
    }

    @AdminRequired
    @GetMapping("/api/admin/chat/attachment/{id}")
    public R<String> staffDownload(@RequestParam Long userId,@PathVariable String id) {
        return load(userId,desk.staff(),id);
    }

    private R<String> load(long uid,Long sid,String id) {
        var rows=db.query("""
                SELECT mime,payload FROM chat_attachment WHERE user_id=? AND id=?
                AND (message_id IS NOT NULL OR staff_id <=> ?)
                """,(r,i)->"data:"+r.getString(1)+";base64,"+Base64.getEncoder().encodeToString(r.getBytes(2)),uid,id,sid);
        if (rows.isEmpty()) throw new BizException(NOT_FOUND);
        return R.ok(rows.get(0));
    }

    @Scheduled(fixedDelay=3600000)
    public void cleanup() {
        db.update("DELETE FROM chat_attachment WHERE message_id IS NULL AND created_at<NOW()-INTERVAL 1 DAY LIMIT 100");
    }
}
