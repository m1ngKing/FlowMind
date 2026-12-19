package dev.flowmind;

import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;
import static dev.flowmind.Actor.current;

@RestController
@RequestMapping("/api")
class WorkspaceApi {
    private final Workspace store;
    private final JdbcTemplate db;

    WorkspaceApi(Workspace store, JdbcTemplate db) {
        this.db = db;
        this.store = store;
    }


    @GetMapping("/workspace")
    Map<String,Object> workspace() {
        return Map.of("apps", store.apps(), "templates", Catalog.TEMPLATES, "docs", store.docs(),
            "runs", store.runs(),
            "name",current().name(),
            "avatar",db.queryForObject("select avatar from accounts where id=?",String.class,current().id()),
            "readUntil",db.queryForObject("select read_until from accounts where id=?",Long.class,current().id()));
    }

    record Profile(String name, String avatar) {}
    @PutMapping("/profile")
    void updateProfile(@RequestBody Profile profile) {
        // Omitted keeps the saved photo for name-only updates. An empty string removes it.
        String avatar = profile.avatar() == null ? null : Avatar.normalize(profile.avatar());
        db.update("update accounts set display_name=?, avatar=coalesce(?,avatar) where id=?",
            required(profile.name(), 16, "显示名称"),avatar,current().id());
    }

    @PutMapping("/notifications/tickets/{number}/read")
    void readTicket(@PathVariable String number) {
        db.update("update ticket_notifications set seen=true where org_id=? and user_id=? and ticket_no=? and delivered is not null",
            current().org(),current().id(),number);
    }

    @PutMapping("/notifications/read")
    void read() {
        db.update("update ticket_notifications set seen=true where org_id=? and user_id=? and delivered is not null and seen=false",
            current().org(),current().id());
        db.update("update accounts set read_until=? where id=?",System.currentTimeMillis(),current().id());
    }

    @PutMapping("/apps/{id}/favorite")
    void favorite(@PathVariable String id, @RequestBody boolean value) {
        var app=store.get(id);
        if(value==app.favorite())return;
        db.update(value?"insert into favorites values(?,?,?)":"delete from favorites where org_id=? and user_id=? and app_id=?",
            current().org(),current().id(),id);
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
        store.insert(current().org(),id, checked(app), System.currentTimeMillis());
        return store.get(id);
    }

    @PutMapping("/apps/{id}")
    void edit(@PathVariable String id, @RequestBody App input) {
        store.get(id);
        var a = checked(input);
        if (db.update("update apps set title=?,summary=?,graph=?,updated=? where org_id=? and id=?",
                a.name(), a.summary(), store.encode(a.nodes()), System.currentTimeMillis(),current().org(), id)==0)
            throw bad("应用不存在");
    }

    @PostMapping("/apps/{id}/publish")
    void publish(@PathVariable String id) {
        store.get(id);
        store.publish(id);
    }

    @PostMapping("/docs")
    void createDoc(@RequestBody Doc d) { store.insertDoc(current().org(),uuid(), checkedDoc(d)); }

    private Doc checkedDoc(Doc d) {
        return new Doc(null, required(d.title(),64,"标题"), required(d.keywords(),256,"关键词"),
            required(d.body(),4000,"正文"));
    }

    @PutMapping("/docs/{id}")
    void editDoc(@PathVariable String id, @RequestBody Doc doc) {
        var d = checkedDoc(doc);
        if (db.update("update docs set title=?,keywords=?,body=? where org_id=? and id=?",
                d.title(), d.keywords(), d.body(),current().org(), id)==0) throw bad("资料不存在");
    }

    @DeleteMapping("/docs/{id}")
    void deleteDoc(@PathVariable String id) {
        db.update("delete from docs where org_id=? and id=?", current().org(),id);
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
