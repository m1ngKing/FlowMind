package dev.flowmind;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/runs")
class RunsApi {
    private final Engine engine;
    private final Workspace store;
    private final JdbcTemplate db;
    private final Map<UUID,Runnable> active = new ConcurrentHashMap<>();

    RunsApi(Engine engine, Workspace store, JdbcTemplate db) {
        this.db = db;
        this.engine = engine;
        this.store = store;
    }

    record Question(String message, String appId, UUID threadId, UUID id, boolean published) {}

    @PostMapping
    ResponseEntity<Run> run(@RequestBody Question question) {
        String input = required(question.message(),500,"输入");
        var app = store.get(Objects.requireNonNullElse(question.appId(),"support"));
        var id = Objects.requireNonNullElseGet(question.id(), UUID::randomUUID);
        String thread = Objects.requireNonNullElseGet(question.threadId(),UUID::randomUUID).toString();
        if (active.putIfAbsent(id, () -> {})!=null) throw bad("正在处理此请求");
        Run result;
        try {
            if (db.queryForObject("select count(*) from runs where id=?", Integer.class,id.toString())>0)
                throw bad("该请求已执行，请刷新查看运行记录");
            active.put(id, Thread.currentThread()::interrupt);
            result = engine.execute(id.toString(),thread,app,input,question.published());
            // Reserve the request ID until commit, but never interrupt a database write.
            active.put(id, () -> {});
            Thread.interrupted();
            store.save(result);
        } finally {
            active.remove(id);
            Thread.interrupted();
        }
        int status = result.error()==null ? 200 : result.error().startsWith("AI 服务") ? 502 : 422;
        return ResponseEntity.status(status).body(result);
    }

    @DeleteMapping("/{id}")
    void stop(@PathVariable UUID id) {
        active.computeIfPresent(id, (key, task) -> {
            task.run();
            return task;
        });
    }
}
