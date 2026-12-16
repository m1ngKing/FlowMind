package dev.flowmind;

import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api")
class WorkspaceApi implements ApplicationRunner {
    private final Workspace store;
    private final JdbcTemplate db;

    WorkspaceApi(Workspace store, JdbcTemplate db) {
        this.db = db;
        this.store = store;
    }
    public void run(ApplicationArguments args) { store.initialize(); }

    @GetMapping("/workspace")
    Map<String,Object> workspace() {
        return Map.of("apps", store.apps(), "templates", Catalog.TEMPLATES, "docs", store.docs(),
            "runs", store.runs(),
            "name", db.queryForObject("select display_name from profile", String.class),
            "readUntil", db.queryForObject("select read_until from profile", Long.class));
    }

    record Profile(String name) {}
    @PutMapping("/profile")
    void rename(@RequestBody Profile profile) {
        db.update("update profile set display_name=?", required(profile.name(), 16, "显示名称"));
    }

    @PutMapping("/notifications/read")
    void read() {
        db.update("update profile set read_until=?", System.currentTimeMillis());
    }

    @PutMapping("/apps/{id}/favorite")
    void favorite(@PathVariable String id, @RequestBody boolean value) {
        if (db.update("update apps set favorite=? where id=?", value, id) == 0) throw bad("应用不存在");
    }

    private App checked(App a) {
        String name = required(a.name(), 32, "应用名称");
        if (!"智能体".equals(a.kind()) && !"工作流".equals(a.kind())) throw bad("未知应用类型");
        String summary = Objects.toString(a.summary(),"").strip();
        if (summary.length()>120) throw bad("描述最多 120 字");
        Engine.check(a.nodes());
        var style = Catalog.TEMPLATES.stream().filter(t -> t.icon().equals(a.icon())).findFirst();
        boolean agent = a.kind().equals("智能体");
        return new App(null, name, a.kind(), summary,
            style.map(App::icon).orElse(agent ? "Bot" : "Workflow"),
            style.map(App::color).orElse(agent ? "green" : "blue"), false, a.nodes(), 0, 0, 0);
    }

    @PostMapping("/apps")
    App create(@RequestBody App app) {
        var id = uuid();
        store.insert(id, checked(app), System.currentTimeMillis());
        return store.get(id);
    }

    @PutMapping("/apps/{id}")
    void edit(@PathVariable String id, @RequestBody App input) {
        var a = checked(input);
        if (db.update("update apps set title=?,summary=?,graph=?,updated=? where id=?",
                a.name(), a.summary(), store.encode(a.nodes()), System.currentTimeMillis(), id)==0)
            throw bad("应用不存在");
    }

    @PostMapping("/apps/{id}/publish")
    void publish(@PathVariable String id) {
        store.get(id);
        store.publish(id);
    }

    @PostMapping("/docs")
    void createDoc(@RequestBody Doc d) { store.insertDoc(uuid(), checkedDoc(d)); }

    private Doc checkedDoc(Doc d) {
        return new Doc(null, required(d.title(),64,"标题"), required(d.keywords(),256,"关键词"),
            required(d.body(),4000,"正文"));
    }

    @PutMapping("/docs/{id}")
    void editDoc(@PathVariable String id, @RequestBody Doc doc) {
        var d = checkedDoc(doc);
        if (db.update("update docs set title=?,keywords=?,body=? where id=?",
                d.title(), d.keywords(), d.body(), id)==0) throw bad("资料不存在");
    }

    @DeleteMapping("/docs/{id}")
    void deleteDoc(@PathVariable String id) {
        db.update("delete from docs where id=?", id);
    }
}

@RestControllerAdvice
class Errors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> invalid(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", Objects.toString(e.getReason(),"请求无效")));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate() {
        return ResponseEntity.status(409).body(Map.of("error", "名称已存在，请换个名字"));
    }
}
