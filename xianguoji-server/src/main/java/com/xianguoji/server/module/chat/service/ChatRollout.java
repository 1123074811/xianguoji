package com.xianguoji.server.module.chat.service;

import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class ChatRollout {
    private final JdbcTemplate db;
    private final IntentModel model;
    private final LocalPlanner planner;
    private final ApplicationEventPublisher events;
    public record Pending(long messageId) {}
    @Value("${CHAT_DAILY_LIMIT:1000}") private int daily;
    @Value("${CHAT_MINUTE_LIMIT:6}") private int minute;
    public record Policy(long revision,String mode,int percentage,String testers) {
        public boolean allows(long uid) {
            return "MODEL".equals(mode) && (Arrays.asList(testers.split(",")).contains(Long.toString(uid))
                    || Math.floorMod(("xgj-intent-"+uid).hashCode(),100)<percentage);
        }
    }
    public Policy current(boolean lock) {
        var rows=db.query("SELECT revision,mode,percentage,testers FROM chat_rollout ORDER BY revision DESC LIMIT 1"
                +(lock?" FOR UPDATE":""),(r,i)->new Policy(r.getLong(1),r.getString(2),r.getInt(3),r.getString(4)));
        return rows.isEmpty()?new Policy(0,"RULES",0,""):rows.get(0);
    }
    public boolean manual() { return "HUMAN".equals(current(false).mode()); }

    @Transactional
    public void configure(Policy p,long sid) {
        if (db.queryForObject("SELECT COUNT(*) FROM staff WHERE id=? AND role='owner' AND status=1",Integer.class,sid)!=1)
            throw new BizException(ResultCode.ACCESS_DENIED);
        if (p.mode()==null || !Set.of("MODEL","RULES","HUMAN").contains(p.mode()) || p.percentage()<0 || p.percentage()>100
                || p.testers()==null || !p.testers().matches("(?:[1-9][0-9]{0,17}(?:,[1-9][0-9]{0,17}){0,49})?")
                || ("MODEL".equals(p.mode()) && !model.configured()))
            throw new BizException(ResultCode.PARAM_ERROR,"请检查灰度配置和模型地址");
        if (current(true).revision()!=p.revision()) throw new BizException(ResultCode.CONFLICT,"配置已变更，请刷新");
        db.update("INSERT INTO chat_rollout(revision,mode,percentage,testers,staff_id) VALUES (?,?,?,?,?)",
                p.revision()+1,p.mode(),p.percentage(),p.testers(),sid);
    }

    public boolean planEnabled() { return planner.enabled(); }

    public boolean defer(long uid, long version,long mid,String text) {
        Policy policy=current(false);
        if (!policy.allows(uid) || !model.configured()) return false;
        boolean permitted=IntentModel.safe(text) || (planner.enabled() && LocalPlanner.safe(text));
        db.update("INSERT INTO chat_inference(message_id,user_id,session_version,revision,outcome) VALUES (?,?,?,?,?)",
                mid,uid,version,policy.revision(),permitted?"PENDING":"RESTRICTED");
        if (permitted) events.publishEvent(new Pending(mid));
        return permitted;
    }

    // Serialize admission on the current rollout row. A recovered attempt consumes quota too.
    boolean reserve(long uid) {
        return daily>0 && minute>0 && db.queryForObject("""
                SELECT COALESCE(SUM(attempts),0) FROM chat_inference WHERE created_at>=CURRENT_DATE""",Long.class)<daily
                && db.queryForObject("""
                SELECT COALESCE(SUM(attempts),0) FROM chat_inference
                WHERE user_id=? AND created_at>=NOW(3)-INTERVAL 1 MINUTE""",Long.class,uid)<minute;
    }

    public Map<String,Object> report(long sid) {
        var data=new LinkedHashMap<String,Object>();
        data.put("policy",current(false));
        data.put("billing","LOCAL_UNMETERED");
        data.put("editable",db.queryForObject("SELECT role='owner' FROM staff WHERE id=?",Boolean.class,sid));
        data.put("configured",model.configured());
        data.put("planner",planner.enabled());
        data.put("published",db.queryForObject("SELECT COUNT(*) FROM support_faq WHERE status='PUBLISHED' AND (valid_until IS NULL OR valid_until>=CURRENT_DATE)",Integer.class));
        data.put("tools", db.queryForList("""
                SELECT message_id traceId,tool,outcome,DATE_FORMAT(created_at,'%H:%i:%s') time
                FROM chat_tool_run ORDER BY id DESC LIMIT 12"""));
        data.put("dailyLimit",daily);
        data.put("minuteLimit",minute);
        data.put("today",db.queryForMap("""
                SELECT COUNT(*) total,COALESCE(SUM(attempts),0) calls,
                COUNT(IF(outcome='MATCH',1,NULL)) matched,
                COUNT(IF(outcome='REUSED',1,NULL)) reused,
                COUNT(IF(outcome IN ('TIMEOUT','INVALID','UNAVAILABLE','EXPIRED'),1,NULL)) errors,
                COUNT(IF(outcome IN ('PENDING','RUNNING'),1,NULL)) pending,
                COUNT(IF(outcome IN ('STALE','ROLLBACK'),1,NULL)) suppressed,
                COUNT(IF(outcome IN ('UNCERTAIN','RESTRICTED','LIMIT','FALLBACK'),1,NULL)) fallback,
                ROUND(AVG(elapsed_ms),1) latency FROM chat_inference WHERE created_at>=CURRENT_DATE"""));
        data.put("latest",db.queryForList("""
                SELECT message_id AS traceId,outcome,intent,model,elapsed_ms AS elapsed,
                DATE_FORMAT(created_at,'%H:%i:%s') AS time FROM chat_inference
                ORDER BY message_id DESC LIMIT 8"""));
        data.put("history",db.queryForList("""
                SELECT revision,mode,percentage,staff_id AS operatorId,DATE_FORMAT(created_at,'%m-%d %H:%i') AS time
                FROM chat_rollout ORDER BY revision DESC LIMIT 5"""));
        return data;
    }
}
