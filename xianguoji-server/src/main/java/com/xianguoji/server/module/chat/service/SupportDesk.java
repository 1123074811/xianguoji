package com.xianguoji.server.module.chat.service;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.PageVO;
import com.xianguoji.server.common.security.LoginContext;
import com.xianguoji.server.common.websocket.WsNotificationService;
import com.xianguoji.server.module.chat.vo.ChatUserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.xianguoji.server.common.result.ResultCode.*;

@Service
@RequiredArgsConstructor
public class SupportDesk {
    private final JdbcTemplate db;
    private final WsNotificationService notifications;
    private final org.springframework.data.redis.core.StringRedisTemplate redis;

    public void presence(boolean available) {
        String key="xgj:chat:online:"+staff();
        if (available) redis.opsForValue().set(key,"1",java.time.Duration.ofSeconds(35));
        else redis.delete(key);
    }

    public boolean available() {
        var ids=db.queryForList("SELECT id FROM staff WHERE status=1 AND role IN ('owner','admin')",Long.class);
        if (ids.isEmpty()) return false;
        var flags=redis.opsForValue().multiGet(ids.stream().map(id->"xgj:chat:online:"+id).toList());
        return flags!=null && flags.contains("1");
    }

    public record Session(String state, long version, Long staffId, String orderNo, String recommendations) {}
    public record Change(String action, Long version, Long targetId) {}

    public void attach(long uid, Long staffId, long messageId, List<String> images) {
        for (String ref : images) {
            int count=db.update("""
                    UPDATE chat_attachment SET message_id=? WHERE id=? AND user_id=? AND staff_id <=> ?
                    AND message_id IS NULL""",messageId,ref.substring(5),uid,staffId);
            if (count!=1) throw new BizException(ACCESS_DENIED,"附件已失效，请重新上传");
        }
    }

    public long staff() {
        Long id = LoginContext.sid();
        if (id == null || !eligible(id)) throw new BizException(ACCESS_DENIED);
        return id;
    }

    private boolean eligible(long id) {
        return db.queryForObject("SELECT COUNT(*) FROM staff WHERE id=? AND status=1 AND role IN ('owner','admin')",
                Integer.class, id) == 1;
    }

    public List<Map<String,Object>> agents() {
        return db.queryForList("SELECT id,name FROM staff WHERE status=1 AND role IN ('owner','admin') AND id<>?", staff());
    }

    public Session current(long uid, boolean lock) {
        if (lock) {
            db.update("INSERT INTO chat_session(user_id) VALUES (?) ON DUPLICATE KEY UPDATE user_id=user_id", uid);
        }
        return db.query("SELECT state,version,staff_id,order_no,IF(updated_at>=NOW()-INTERVAL 10 MINUTE,recommendations,NULL) FROM chat_session WHERE user_id=?"
                        + (lock ? " FOR UPDATE" : ""),
                (r,i) -> new Session(r.getString(1), r.getLong(2), r.getObject(3,Long.class),
                        r.getString(4),r.getString(5)), uid).stream()
                .findFirst().orElse(new Session("AI_ACTIVE",0,null,null,null));
    }

    // The caller holds the session lock. Only the most recent explicit question can be confirmed.
    public String pendingQuestion(long uid,long version) {
        return db.query("""
                SELECT m.cards FROM chat_session s JOIN chat_message m ON m.id=s.last_id AND m.user_id=s.user_id
                WHERE s.user_id=? AND s.state='AI_ACTIVE' AND s.version=? AND m.session_version=s.version
                  AND m.actor_kind='ASSISTANT' AND m.cards IS NOT NULL AND m.created_at>=NOW()-INTERVAL 10 MINUTE
                """,(r,i)->r.getString(1),uid,version).stream().findFirst().orElse(null);
    }

    public boolean latestAnswer(long uid,long mid) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM chat_session s JOIN chat_message m ON m.id=s.last_id AND m.user_id=s.user_id
                WHERE s.user_id=? AND s.last_id=? AND m.actor_kind='ASSISTANT' AND m.session_version=s.version
                """,Integer.class,uid,mid)==1;
    }

    // Only inspect the message immediately before the buyer's current turn.
    public boolean previousMiss(long uid,long version) {
        var flags=db.query("""
                SELECT actor_kind='ASSISTANT' AND session_version=? AND created_at>=NOW()-INTERVAL 10 MINUTE
                    AND IF(JSON_VALID(cards),JSON_EXTRACT(cards,'$[0].recovery')=TRUE,FALSE)
                FROM chat_message WHERE user_id=? ORDER BY id DESC LIMIT 1 OFFSET 1
                """,(r,i)->r.getBoolean(1),version,uid);
        return !flags.isEmpty() && flags.get(0);
    }

    public boolean isLegacy(long uid) {
        return db.queryForObject("SELECT COUNT(*) FROM chat_message WHERE user_id=? AND actor_kind IS NULL",Long.class,uid)>0
                && db.queryForObject("SELECT last_id IS NULL FROM chat_session WHERE user_id=?",Boolean.class,uid);
    }

    public List<Long> receipts(long uid,List<Long> ids,boolean admin) {
        if (admin) staff();
        if (ids.isEmpty() || ids.size()>100) throw new BizException(PARAM_ERROR);
        var params=new java.util.ArrayList<Object>();
        params.add(uid);
        params.add(admin?1:0);
        params.addAll(ids);
        String marks=String.join(",",java.util.Collections.nCopies(ids.size(),"?"));
        return db.queryForList("SELECT id FROM chat_message WHERE user_id=? AND sender_type=? AND is_read=1 AND id IN ("+marks+")",
                Long.class,params.toArray());
    }

    public void last(long uid,long id,String recommendations) {
        db.update("UPDATE chat_session SET last_id=?,recommendations=? WHERE user_id=?",id,recommendations,uid);
    }

    public Session change(long uid, Session s, Change change, String reason, Long sid) {
        String action = change.action();
        if ("handoff".equals(action) && List.of("QUEUED","HUMAN_ACTIVE").contains(s.state())) return s;
        if (change.version() == null || change.version() != s.version())
            throw new BizException(CONFLICT,"接待状态已变更，请刷新后重试");
        String state;
        Long target = null;
        switch (action) {
            case "open" -> {
                if (!"CLOSED".equals(s.state())) throw new BizException(CONFLICT);
                state = "AI_ACTIVE";
            }
            case "handoff" -> {
                if (!"AI_ACTIVE".equals(s.state())) throw new BizException(CONFLICT);
                state = "QUEUED";
            }
            case "claim" -> {
                if (sid == null || !"QUEUED".equals(s.state())) throw new BizException(CONFLICT);
                state = "HUMAN_ACTIVE";
                target = sid;
            }
            case "transfer","requeue","close" -> {
                if (sid == null || !"HUMAN_ACTIVE".equals(s.state()) ||
                        (!sid.equals(s.staffId()) && !"owner".equals(LoginContext.get().getStaffRole())))
                    throw new BizException(ACCESS_DENIED);
                if ("transfer".equals(action)) {
                    target = change.targetId();
                    if (target == null || target.equals(s.staffId()) || !eligible(target))
                        throw new BizException(PARAM_ERROR,"请选择在职的其他客服");
                    state = "HUMAN_ACTIVE";
                } else state = "close".equals(action) ? "CLOSED" : "QUEUED";
            }
            default -> throw new BizException(PARAM_ERROR);
        }
        boolean clear = "open".equals(action) || "CLOSED".equals(s.state());
        db.update("""
                UPDATE chat_session SET state=?,version=version+1,staff_id=?,
                queued_at=IF(?='QUEUED',NOW(),NULL),reason=IF(?='QUEUED',COALESCE(?,reason),IF(?='HUMAN_ACTIVE',reason,NULL)),
                order_no=IF(?,NULL,order_no),recommendations=IF(?,NULL,recommendations)
                WHERE user_id=?""",state,target,state,state,reason,state,clear,clear,uid);
        db.update("INSERT INTO chat_event(user_id,version,action,operator_id,target_id) VALUES (?,?,?,?,?)",
                uid,s.version()+1,action,sid,target);
        if ("QUEUED".equals(state)) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() {
                    try {
                        notifications.notifySystem("新咨询待接待","请进入在线客服查看待接待队列","/chat");
                    } catch (RuntimeException ex) {
                        org.slf4j.LoggerFactory.getLogger(SupportDesk.class).warn("客服队列已保存，通知失败",ex);
                    }
                }
            });
        }
        return current(uid,false);
    }

    public PageVO<ChatUserVO> users(int page, int size, String filter, String keyword) {
        long sid = staff();
        String where = switch (filter) {
            case "mine" -> " AND s.staff_id=?";
            case "all" -> " AND ? IS NOT NULL";
            case "QUEUED","CLOSED","AI_ACTIVE","HUMAN_ACTIVE" -> " AND s.state=?";
            default -> throw new BizException(PARAM_ERROR);
        };
        Object value = List.of("mine","all").contains(filter) ? sid : filter;
        String from = " FROM chat_session s JOIN user u ON u.id=s.user_id WHERE s.last_id IS NOT NULL"
                + where + " AND (?='' OR LOCATE(?,u.nickname)>0 OR u.id=CAST(? AS CHAR))";
        long count = db.queryForObject("SELECT COUNT(*)"+from,Long.class,value,keyword,keyword,keyword);
        var rows = db.query("""
                SELECT q.*,m.content,m.created_at,
                (SELECT COUNT(*) FROM chat_message c WHERE c.user_id=q.user_id AND c.sender_type=0 AND c.is_read=0) unread
                FROM (SELECT s.*,u.nickname,u.avatar""" + from + """
                 ORDER BY (s.state='QUEUED') DESC,s.queued_at,s.last_id DESC LIMIT ? OFFSET ?) q
                JOIN chat_message m ON m.id=q.last_id
                ORDER BY (q.state='QUEUED') DESC,q.queued_at,q.last_id DESC
                """, (r,i) -> ChatUserVO.builder().userId(r.getLong("user_id")).nickname(r.getString("nickname"))
                .avatar(r.getString("avatar")).lastMessage(r.getString("content")).lastTime(r.getTimestamp("created_at").toLocalDateTime())
                .state(r.getString("state")).version(r.getLong("version")).mine(Objects.equals(sid,r.getObject("staff_id",Long.class)))
                .queuedAt(r.getObject("queued_at",java.time.LocalDateTime.class)).reason(r.getString("reason"))
                .orderNo(r.getString("order_no")).unreadCount(r.getInt("unread")).build(),
                value,keyword,keyword,keyword,size,(long)(page-1)*size);
        return new PageVO<>(count,rows,page,size);
    }
}
