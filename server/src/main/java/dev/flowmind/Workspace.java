package dev.flowmind;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static dev.flowmind.Domain.*;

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

    @Transactional
    public void initialize() {
        if (db.queryForObject("select count(*) from profile", Integer.class) != 0) {
            // Upgrade an existing workspace without touching any user-created app.
            if (db.queryForObject("select count(*) from apps where id='chat'", Integer.class) == 0) {
                var chat = Catalog.CHAT;
                String name = chat.name();
                for (int i=2; db.queryForObject("select count(*) from apps where title=?", Integer.class, name)>0; i++)
                    name = chat.name()+" "+i;
                insert(chat.id(), new App(chat.id(), name, chat.kind(), chat.summary(), chat.icon(), chat.color(),
                    false, chat.nodes(), 0, 0, 0), System.currentTimeMillis());
            }
            return;
        }
        db.update("insert into profile(id,display_name) values(1,'Ming')");
        long time = System.currentTimeMillis() - Catalog.TEMPLATES.size();
        for (var a : Catalog.TEMPLATES.reversed()) insert(a.id(), a, time++);
        Catalog.DOCS.forEach(d -> insertDoc(d.id(), d));
    }

    void insertDoc(String id, Doc d) {
        db.update("insert into docs values(?,?,?,?)", id, d.title(), d.keywords(), d.body());
    }

    void insert(String id, App a, long time) {
        db.update("""
            insert into apps(id,title,kind,summary,icon,color,graph,created,updated)
            values(?,?,?,?,?,?,?,?,?)
            """, id, a.name(), a.kind(), a.summary(), a.icon(), a.color(), encode(a.nodes()), time, time);
    }

    private final RowMapper<App> appRow = (r,i) -> new App(r.getString("id"), r.getString("title"),
        r.getString("kind"), r.getString("summary"), r.getString("icon"), r.getString("color"),
        r.getBoolean("favorite"), Arrays.asList(decode(r.getString("graph"), Node[].class)),
        r.getInt("version"), r.getLong("created"), r.getLong("updated"));

    App get(String id) {
        return db.query("select * from apps where id=?", appRow, id).stream()
            .findFirst().orElseThrow(() -> bad("应用不存在"));
    }

    List<App> apps() {
        return db.query("select * from apps order by updated desc", appRow);
    }

    List<Doc> docs() {
        return db.query("select * from docs order by title",
            (r,i) -> new Doc(r.getString(1), r.getString(2), r.getString(3), r.getString(4)));
    }

    @Transactional
    public void publish(String id) {
        var a = db.queryForObject("select * from apps where id=? for update", appRow, id);
        Engine.order(a.nodes());
        db.update("insert into releases values(?,?,?)", id, a.version()+1, encode(a.nodes()));
        db.update("update apps set version=version+1 where id=?", id);
    }

    List<Node> release(App a) {
        if (a.version() < 1) throw bad("请先发布版本");
        var graph = db.queryForObject("select graph from releases where app_id=? and version=?",
                String.class, a.id(), a.version());
        return Arrays.asList(decode(graph, Node[].class));
    }

    private final RowMapper<Run> runRow = (r,i) -> new Run(r.getString("id"), r.getString("app_id"),
        r.getString("thread_id"), r.getLong("started"), r.getLong("elapsed"), r.getString("message"),
        decode(r.getString("result"), Answer.class), r.getString("failure"), r.getInt("version"));

    List<Run> runs() {
        return db.query("select * from runs order by started desc", runRow);
    }

    List<Run> recent(String app, String thread) {
        return db.query("""
            select * from runs where app_id=? and thread_id=? and failure is null
            order by started desc limit 4
            """, runRow, app, thread).reversed();
    }

    @Transactional
    public void save(Run run) {
        db.update("insert into runs values(?,?,?,?,?,?,?,?,?)", run.id(), run.appId(), run.threadId(),
            run.started(), run.elapsedMs(), run.message(), encode(run.answer()), run.error(), run.version());
        db.update("update apps set updated=? where id=? and updated<?", run.started(), run.appId(), run.started());
    }
}
