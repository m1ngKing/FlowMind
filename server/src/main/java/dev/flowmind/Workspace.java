package dev.flowmind;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static dev.flowmind.Domain.*;
import static dev.flowmind.Actor.current;

@Service
class Workspace {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    Workspace(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    String encode(Object obj) {
        try { return json.writeValueAsString(obj); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    <T> T decode(String text, Class<T> type) {
        try { return json.readValue(text, type); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    void seed(String org) {
        long time=System.currentTimeMillis()-Catalog.TEMPLATES.size();
        for(var app:Catalog.TEMPLATES.reversed())insert(org,app.id(),app,time++);
        Catalog.DOCS.forEach(d->insertDoc(org,d.id(),d));
    }

    void insertDoc(String org,String id,Doc d) {
        db.update("insert into docs values(?,?,?,?,?)",org,id,d.title(),d.keywords(),d.body());
    }

    void insert(String org,String id,App a,long time) {
        db.update("""
            insert into apps(org_id,id,title,kind,summary,icon,color,graph,created,updated)
            values(?,?,?,?,?,?,?,?,?,?)
            """,org,id,a.name(),a.kind(),a.summary(),a.icon(),a.color(),encode(a.nodes()),time,time);
    }

    private static final String SELECT_APPS = """
        select a.*, exists(select 1 from favorites f where f.org_id=a.org_id and f.app_id=a.id
            and f.user_id=?) as favorite from apps a where a.org_id=? and a.id <> 'mail'
        """;

    private final RowMapper<App> appRow = (r,i) -> new App(r.getString("id"), r.getString("title"),
        r.getString("kind"), r.getString("summary"), r.getString("icon"), r.getString("color"),
        r.getBoolean("favorite"), Arrays.asList(decode(r.getString("graph"), Node[].class)),
        r.getInt("version"), r.getLong("created"), r.getLong("updated"));

    App get(String id) {
        return db.query(SELECT_APPS+" and a.id=?", appRow, current().id(),current().org(),id).stream()
            .findFirst().orElseThrow(() -> bad("应用不存在"));
    }

    List<App> apps() {
        return db.query(SELECT_APPS+" order by updated desc", appRow,current().id(),current().org());
    }

    List<Doc> docs() {
        return db.query("select id,title,keywords,body from docs where org_id=? order by title",
            (r,i) -> new Doc(r.getString(1), r.getString(2), r.getString(3), r.getString(4)),current().org());
    }

    @Transactional
    public void publish(String id) {
        var a = db.queryForObject(SELECT_APPS+" and a.id=? for update", appRow,current().id(),current().org(),id);
        Engine.order(a.nodes());
        db.update("insert into releases values(?,?,?,?)",current().org(),id, a.version()+1, encode(a.nodes()));
        db.update("update apps set version=version+1 where org_id=? and id=?",current().org(),id);
    }

    List<Node> release(App a) {
        if (a.version() < 1) throw bad("请先发布版本");
        var graph = db.queryForObject("select graph from releases where org_id=? and app_id=? and version=?",
                String.class,current().org(),a.id(), a.version());
        return Arrays.asList(decode(graph, Node[].class));
    }

    private static final String SELECT_RUNS = """
        select r.*, a.parent_id, (a.state in ('FAILED','STOPPED') and not exists
            (select 1 from workflow_attempts child where child.org_id=r.org_id and child.user_id=r.user_id
            and child.parent_id=r.id)) as resumable
        from runs r left join workflow_attempts a on a.org_id=r.org_id and a.user_id=r.user_id and a.id=r.id
        where r.org_id=? and r.user_id=?
        """;

    private final RowMapper<Run> runRow = (r,i) -> new Run(r.getString("id"), r.getString("app_id"),
        r.getString("thread_id"), r.getLong("started"), r.getLong("elapsed"), r.getString("message"),
        decode(r.getString("result"), Answer.class), r.getString("failure"), r.getInt("version"),
        r.getString("parent_id"),r.getBoolean("resumable"));

    List<Run> runs() {
        return db.query(SELECT_RUNS+" order by r.started desc",runRow,current().org(),current().id());
    }

    List<Run> recent(String app, String thread) {
        return db.query(SELECT_RUNS+"""
            and r.app_id=? and r.thread_id=? and r.failure is null
            order by r.started desc limit 4
            """,runRow,current().org(),current().id(), app, thread).reversed();
    }

    Run history(String id) {
        return db.queryForObject(SELECT_RUNS+" and r.id=? and r.failure is null",runRow,current().org(),current().id(),id);
    }

    void save(String org, String user, Run run) {
        db.update("insert into runs values(?,?,?,?,?,?,?,?,?,?,?)",org,user,run.id(), run.appId(), run.threadId(),
            run.started(), run.elapsedMs(), run.message(), encode(run.answer()), run.error(), run.version());
        db.update("update apps set updated=? where org_id=? and id=? and updated<?",run.started(),org,run.appId(), run.started());
    }
}
