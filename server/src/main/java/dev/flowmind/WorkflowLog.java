package dev.flowmind;

import java.util.*;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@Service
class WorkflowLog {
    private final JdbcTemplate db;
    private final Workspace store;
    private final org.springframework.context.ApplicationEventPublisher events;

    WorkflowLog(JdbcTemplate db, Workspace store, org.springframework.context.ApplicationEventPublisher events) {
        this.db = db;
        this.store = store;
        this.events = events;
    }

    record Attempt(String id, String parent, long started, Plan plan, Map<String,Outcome> results) {
        long elapsed() { return Math.max(0,System.currentTimeMillis()-started); }
    }

    private Map<String,Outcome> read(String text, boolean reuse) {
        var results = new LinkedHashMap<String,Outcome>();
        for (var result : store.decode(text,Outcome[].class)) {
            var s = result.step();
            if (result.error()!=null) continue;
            if (reuse && result.output()!=null)
                result = new Outcome(result.output(),result.matched(),null,
                    new Step(s.name(),s.detail(),0,s.nodeId(),"reused",null));
            results.put(s.nodeId(),result);
        }
        return results;
    }

    @Transactional
    public Attempt begin(String id, RunsApi.Question request) {
        var actor = current();
        String org = actor.org(), user = actor.id();
        if (db.queryForObject("select count(*) from runs where org_id=? and user_id=? and id=?",
            Integer.class,org,user,id)>0) throw bad("该请求已执行，请刷新查看运行记录");
        Attempt attempt;
        if (request.resumeFrom()==null) {
            String message = required(request.message(),500,"输入");
            var app = store.get(Objects.requireNonNullElse(request.appId(),"support"));
            String thread = Objects.requireNonNullElseGet(request.threadId(),UUID::randomUUID).toString();
            var nodes = request.published() ? store.release(app) : app.nodes();
            Engine.order(nodes);
            var history = store.recent(app.id(),thread).stream().map(Run::id).toList();
            String model = request.documentModel();
            if (model!=null && (!Set.of("lora","qlora").contains(model) || !"support".equals(app.id()) ||
                nodes.size()!=1 || !"support".equals(nodes.getFirst().type()))) throw bad("该模型仅适用于智能客服文档问答");
            var plan = new Plan(app.id(),thread,message,request.published()?app.version():0,nodes,history,model);
            attempt = new Attempt(id,null,System.currentTimeMillis(),plan,new LinkedHashMap<>());
        } else {
            String parent = request.resumeFrom().toString();
            attempt = db.query("""
                select snapshot,progress from workflow_attempts where org_id=? and user_id=? and id=?
                and state in ('FAILED','STOPPED')
                """,(r,i) -> new Attempt(id,parent,System.currentTimeMillis(),
                    store.decode(r.getString(1),Plan.class),read(r.getString(2),true)),org,user,parent)
                .stream().findFirst().orElseThrow(()->bad("没有可恢复的运行记录"));
            // Never accept a replacement graph, thread or input when reusing cached nodes.
            var plan = attempt.plan();
            if ((request.appId()!=null && !plan.appId().equals(request.appId()))
                || (request.threadId()!=null && !plan.threadId().equals(request.threadId().toString()))
                || (request.message()!=null && !plan.message().equals(request.message())))
                throw bad("恢复时不能修改应用、会话或输入，请完整重跑");
            Engine.order(plan.nodes());
        }
        try {
            db.update("insert into workflow_attempts values(?,?,?,?,?,0,'RUNNING',?,?)",
                org,user,id,attempt.parent(),attempt.started(),store.encode(attempt.plan()),store.encode(attempt.results().values()));
        } catch (DuplicateKeyException duplicate) {
            throw bad("该请求已经执行或已恢复，请刷新查看最新记录");
        }
        return attempt;
    }

    void checkpoint(Attempt attempt) {
        db.update("""
            update workflow_attempts set elapsed=?,progress=? where org_id=? and user_id=? and id=? and state='RUNNING'
            """,attempt.elapsed(),store.encode(attempt.results().values()),current().org(),current().id(),attempt.id());
    }

    @Transactional
    public Run complete(Attempt attempt, String error) {
        return commit(current().org(),current().id(),attempt,error,attempt.elapsed());
    }

    private Run commit(String org, String user, Attempt attempt, String error, long elapsed) {
        var run = Engine.summarize(attempt,error,elapsed);
        String state = run.error()==null?"SUCCEEDED":"已停止".equals(run.error())?"STOPPED":"FAILED";
        String progress = run.error()==null ? "[]" : store.encode(attempt.results().values());
        if (db.update("""
            update workflow_attempts set state=?,elapsed=?,progress=?
            where org_id=? and user_id=? and id=? and state='RUNNING'
            """,state,elapsed,progress,org,user,attempt.id())!=1) throw bad("运行已结束");
        store.save(org,user,run);
        events.publishEvent(new RunMetrics.Completed(state,elapsed,run.answer().tokens(),run.answer().steps()));
        return run;
    }

    // Single-instance local deployment. Recovery never starts model calls without a user request.
    @EventListener(ApplicationStartedEvent.class)
    @Transactional
    public void recoverInterrupted() {
        db.query("select * from workflow_attempts where state='RUNNING' for update", r -> {
            var attempt = new Attempt(r.getString("id"),r.getString("parent_id"),r.getLong("started"),
                store.decode(r.getString("snapshot"),Plan.class),read(r.getString("progress"),false));
            commit(r.getString("org_id"),r.getString("user_id"),attempt,"已停止",r.getLong("elapsed"));
        });
    }
}
