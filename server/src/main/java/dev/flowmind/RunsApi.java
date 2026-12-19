package dev.flowmind;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.springframework.http.ResponseEntity;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/runs")
class RunsApi {
    private final Engine engine;
    private final Workspace store;
    private final WorkflowLog log;
    private final Map<UUID,WorkflowTask> active = new ConcurrentHashMap<>();

    RunsApi(Engine engine, Workspace store, WorkflowLog log) {
        this.log = log;
        this.engine = engine;
        this.store = store;
    }

    record Question(String message, String appId, UUID threadId, UUID id, boolean published, UUID resumeFrom, String documentModel) {
        Question(String message,String appId,UUID threadId,UUID id,boolean published) {
            this(message,appId,threadId,id,published,null,null);
        }
    }

    @GetMapping("/model")
    Engine.ModelInfo modelInfo() {
        return engine.modelInfo();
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
        var id = Objects.requireNonNullElseGet(question.id(), UUID::randomUUID);
        var task = new WorkflowTask();
        if (active.putIfAbsent(id, task)!=null) throw bad("正在处理此请求");
        try {
            var attempt = log.begin(id.toString(),question);
            String error = null;
            try {
                Consumer<String> output = null;
                if (stream != null) {
                    send(stream,"start",Map.of("id",id,"threadId",attempt.plan().threadId()));
                    output = text -> send(stream,"delta",Map.of("text",text));
                }
                task.begin();
                var history = attempt.plan().history().stream().map(store::history).toList();
                engine.execute(attempt,history,output,task,()->{
                    if (!task.stopped()) log.checkpoint(attempt);
                });
            } catch (RuntimeException unexpected) {
                if (!task.stopped()) {
                    LoggerFactory.getLogger(RunsApi.class).warn("Workflow {} interrupted ({})",id,
                        unexpected.getClass().getSimpleName());
                    error = "执行中断，请检查服务后从断点继续";
                }
            }
            if (task.finish()) error = "已停止";
            return log.complete(attempt,error);
        } finally {
            task.finish();
            active.remove(id);
        }
    }

    @DeleteMapping("/{id}")
    void stop(@PathVariable UUID id) {
        var task = active.get(id);
        if (task != null && task.actor.id().equals(Actor.current().id()) && task.actor.org().equals(Actor.current().org()))
            task.stop().forEach(engine::cancel);
    }
}
