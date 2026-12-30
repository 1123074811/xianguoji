package com.xianguoji.server.module.chat.service;

import com.xianguoji.server.module.chat.service.impl.ChatServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.atomic.AtomicBoolean;

@Service
@RequiredArgsConstructor
public class InferenceWorker {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final SupportDesk desk;
    private final ChatRollout rollout;
    private final IntentModel model;
    private final LocalPlanner planner;
    private final ChatServiceImpl chat;
    private final AtomicBoolean busy=new AtomicBoolean();
    @Value("${CHAT_TRACE_DAYS:30}") private int retention;

    record Job(long mid,long uid,long version,long revision,int attempts,String text,boolean expired) {
        Job handled() { return new Job(mid,uid,version,revision,attempts,null,expired); }
    }

    // Fast path on commit. The poller also recovers interrupted work after a restart.
    @Async
    @TransactionalEventListener
    public void submitted(ChatRollout.Pending pending) {
        drain();
    }

    @Async
    @Scheduled(fixedDelay=1000,initialDelay=3000)
    public void drain() {
        if (!busy.compareAndSet(false,true)) return;
        try {
            // 仅在本轮排队期间复用已校验的只读工具列表。每个买家的权限、数据和回复均单独计算。
            var plans = new java.util.HashMap<String,LocalPlanner.Plan>();
            long revision = -1;
            for (int i = 0; i < 256; i++) {
                long batchRevision = revision;
                var job = tx.execute(status -> claim(plans, batchRevision));
                if (job == null) break;
                if (job.revision() != revision) {
                    plans.clear();
                    revision = job.revision();
                }
                if (job.text() == null) continue;
                long start=System.nanoTime();
                var tasks=SupportAgent.plan(job.text());
                boolean multi=SupportAgent.needsPlanner(job.text(),tasks);
                var result=multi ? null : model.predict(job.text());
                var plan=multi || result.outcome().equals("RESTRICTED") || result.outcome().equals("UNCERTAIN")
                        ? planner.predict(job.text()) : null;
                if (multi && plan==null) result=new IntentModel.Result("FALLBACK",null);
                var verdict=plan==null?result:new IntentModel.Result("MATCH",null);
                if (multi && plan != null && plan.knowledge() == null) plans.put(job.text(),plan);
                var chosen=plan;
                int elapsed=(int)((System.nanoTime()-start)/1_000_000);
                tx.executeWithoutResult(status->finish(job,verdict,elapsed,chosen));
            }
        } finally { busy.set(false); }
    }

    private Job claim(java.util.Map<String,LocalPlanner.Plan> plans, long revision) {
        var rows=db.query("""
                SELECT message_id,user_id,session_version,revision,attempts,
                (SELECT content FROM chat_message WHERE id=message_id AND actor_kind='BUYER'),
                created_at<NOW(3)-INTERVAL 30 SECOND
                FROM chat_inference WHERE outcome='PENDING'
                OR (outcome='RUNNING' AND updated_at<NOW(3)-INTERVAL 10 SECOND)
                ORDER BY message_id LIMIT 1 FOR UPDATE SKIP LOCKED""",
                (r,i)->new Job(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getInt(5),r.getString(6),r.getBoolean(7)));
        if (rows.isEmpty()) return null;
        Job job=rows.get(0);
        var p=rollout.current(true);
        String skip=null;
        if (p.revision()!=job.revision() || !p.allows(job.uid())) skip="ROLLBACK";
        else if (job.expired() || job.attempts()>=2) skip="EXPIRED";
        else if (!active(job)) skip="STALE";
        else if (revision == job.revision() && plans.containsKey(job.text())) {
            var plan=plans.get(job.text());
            complete(job,"REUSED",null,null,plan);
            return job.handled();
        } else if (!rollout.reserve(job.uid())) skip="LIMIT";
        if (skip!=null) {
            complete(job,skip,null,null,null);
            return job.handled();
        }
        db.update("UPDATE chat_inference SET outcome='RUNNING',attempts=attempts+1 WHERE message_id=?",job.mid());
        return job;
    }

    private boolean active(Job job) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM chat_session WHERE user_id=? AND state='AI_ACTIVE'
                AND version=? AND last_id=? FOR UPDATE""",Integer.class,job.uid(),job.version(),job.mid())==1;
    }

    private void finish(Job job,IntentModel.Result result,int elapsed,LocalPlanner.Plan plan) {
        var attempts=db.queryForList("""
                SELECT attempts FROM chat_inference WHERE message_id=? AND outcome='RUNNING' FOR UPDATE""",
                Integer.class,job.mid());
        if (attempts.isEmpty() || attempts.get(0)!=job.attempts()+1) return;
        complete(job,result.outcome(),result.prediction(),elapsed,plan);
    }

    private void complete(Job job,String outcome,IntentModel.Prediction prediction,Integer elapsed,LocalPlanner.Plan plan) {
        var p=rollout.current(true);
        var session=desk.current(job.uid(),true);
        if (!active(job)) outcome="STALE";
        else {
            if (p.revision()!=job.revision()) outcome="ROLLBACK";
            if (("MATCH".equals(outcome) || "REUSED".equals(outcome)) && plan!=null) {
                var answer=plan.knowledge()==null?null:planner.cite(plan.knowledge());
                if(answer==SupportRules.UNKNOWN) outcome="UNCERTAIN";
                chat.finishPlan(job.uid(),session,job.mid(),job.text(),plan.tools(),answer);
            } else {
                String question="MATCH".equals(outcome)?IntentModel.question(prediction.intent(),job.text()):"";
                if ("MATCH".equals(outcome) && question.isEmpty()) outcome="UNCERTAIN";
                var fallback=SupportAgent.plan(job.text());
                if (!"HUMAN".equals(p.mode()) && SupportAgent.needsPlanner(job.text(),fallback))
                    chat.finishPlan(job.uid(),session,job.mid(),job.text(),fallback,null);
                else chat.finishInference(job.uid(),session,question,"HUMAN".equals(p.mode()));
            }
        }
        db.update("""
                UPDATE chat_inference SET outcome=?,intent=?,model=?,elapsed_ms=? WHERE message_id=?""",
                outcome,plan!=null?(plan.knowledge()!=null?"FAQ":"PLAN"):prediction==null?null:prediction.intent().name(),
                plan!=null?plan.engine():prediction==null?null:prediction.version(),
                elapsed,job.mid());
    }

    @Scheduled(cron="0 25 3 * * ?")
    public void purge() {
        db.update("DELETE FROM chat_tool_run WHERE created_at<CURRENT_DATE-INTERVAL ? DAY",Math.max(1,retention));
        db.update("""
                DELETE FROM chat_inference WHERE created_at<CURRENT_DATE-INTERVAL ? DAY
                AND outcome NOT IN ('PENDING','RUNNING')""",Math.max(1,retention));
    }
}
