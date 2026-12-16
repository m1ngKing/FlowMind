package dev.flowmind;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/runs")
class RunsApi {
    private final Engine engine;
    private final Workspace store;
    private final JdbcTemplate db;
    private final Map<UUID,Task> active = new ConcurrentHashMap<>();

    RunsApi(Engine engine, Workspace store, JdbcTemplate db) {
        this.db = db;
        this.engine = engine;
        this.store = store;
    }

    record Question(String message, String appId, UUID threadId, UUID id, boolean published) {}

    @GetMapping("/model")
    Engine.ModelInfo modelInfo() {
        return engine.modelInfo();
    }

    // Only interrupt during execution. Reserve the ID through the database commit.
    private static final class Task {
        private final String userId = Actor.current().id();
        private Thread owner;
        private boolean cancelled;

        synchronized void begin() {
            owner = Thread.currentThread();
            if (cancelled) owner.interrupt();
        }

        synchronized void stop() {
            cancelled = true;
            if (owner != null) owner.interrupt();
        }

        synchronized boolean finish() {
            owner = null;
            Thread.interrupted();
            return cancelled;
        }
    }

    @PostMapping
    ResponseEntity<Run> run(@RequestBody Question question) {
        var result = execute(question, null);
        int status = result.error()==null ? 200 : result.error().startsWith("AI 服务") ? 502 : 422;
        return ResponseEntity.status(status).body(result);
    }

    @PostMapping("/stream")
    void stream(@RequestBody Question question, HttpServletResponse response) {
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setHeader("Cache-Control","no-cache, no-transform");
        response.setHeader("X-Accel-Buffering","no");
        try {
            var run = execute(question, response);
            send(response,"done",run);
        } catch (ResponseStatusException e) {
            send(response,"failed",Map.of("error", Objects.toString(e.getReason(),"请求无效")));
        }
    }

    private void send(HttpServletResponse response, String event, Object value) {
        try {
            var output = response.getOutputStream();
            output.write(("event: "+event+"\ndata: "+store.encode(value)+"\n\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.flush();
        } catch (IOException e) {
            throw new IllegalArgumentException("浏览器连接已断开");
        }
    }

    private Run execute(Question question, HttpServletResponse stream) {
        String input = required(question.message(),500,"输入");
        var app = store.get(Objects.requireNonNullElse(question.appId(),"support"));
        var id = Objects.requireNonNullElseGet(question.id(), UUID::randomUUID);
        String thread = Objects.requireNonNullElseGet(question.threadId(),UUID::randomUUID).toString();
        var task = new Task();
        if (active.putIfAbsent(id, task)!=null) throw bad("正在处理此请求");
        try {
            if (db.queryForObject("select count(*) from runs where org_id=? and user_id=? and id=?", Integer.class,Actor.current().org(),Actor.current().id(),id.toString())>0)
                throw bad("该请求已执行，请刷新查看运行记录");
            Consumer<String> output = null;
            if (stream != null) {
                send(stream,"start",Map.of("id",id,"threadId",thread));
                output = text -> send(stream,"delta",Map.of("text",text));
            }
            task.begin();
            Run result = engine.execute(id.toString(),thread,app,input,question.published(),output);
            if (task.finish()) {
                var answer = result.answer();
                result = new Run(result.id(),result.appId(),thread,result.started(),result.elapsedMs(),input,
                    new Answer("", answer.source(), answer.mode(), answer.steps(), answer.tokens()),
                    "已停止",result.version());
            }
            store.save(result);
            return result;
        } finally {
            task.finish();
            active.remove(id);
        }
    }

    @DeleteMapping("/{id}")
    void stop(@PathVariable UUID id) {
        var task = active.get(id);
        if (task != null && task.userId.equals(Actor.current().id())) {
            task.stop();
            engine.cancel(id);
        }
    }
}
