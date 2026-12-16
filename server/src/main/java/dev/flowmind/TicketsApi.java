package dev.flowmind;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/tickets")
class TicketsApi {
    record Confirmation(boolean confirmed,String reason) {}
    record Ticket(String number,String orderNumber,String reason,long created) {}
    private final JdbcTemplate db;
    private final Workspace store;
    TicketsApi(JdbcTemplate db,Workspace store) {
        this.db=db;
        this.store=store;
    }

    @GetMapping
    List<Ticket> list() {
        return db.query("""
            select ticket_no,order_no,reason,created from service_tickets
            where org_id=? and user_id=? order by created desc
            """,(r,i)->new Ticket(r.getString(1),r.getString(2),r.getString(3),r.getLong(4)),
            current().org(),current().id());
    }

    @PostMapping("/{runId}/confirm")
    @Transactional
    public Ticket confirm(@PathVariable UUID runId,@RequestBody Confirmation request) {
        if(!request.confirmed()) throw bad("请先确认售后申请");
        var reason=required(request.reason(),500,"申请说明");
        var me=current();
        var answer=db.query("""
            select result from runs where org_id=? and user_id=? and id=? and app_id='support' and failure is null
            """,(r,i)->store.decode(r.getString(1),Answer.class),me.org(),me.id(),runId.toString())
            .stream().findFirst().orElseThrow(()->bad("没有可确认的申请"));
        var action=answer.action();
        if(action==null || !"prepare_ticket".equals(action.tool()) || action.number().isBlank())
            throw bad("这条消息没有待确认的工单");
        // Serialize concurrent retries for this order, including a new draft in another thread.
        var number=db.query("""
            select order_no from service_orders where org_id=? and user_id=? and order_no=? for update
            """,(r,i)->r.getString(1),me.org(),me.id(),action.number())
            .stream().findFirst().orElseThrow(Orders::missing);
        var existing=list().stream().filter(t->t.orderNumber().equals(number)).findFirst();
        if(existing.isPresent()) return existing.get();
        var latest=db.queryForObject("""
            select r.id from runs r join runs draft
              on r.org_id=draft.org_id and r.user_id=draft.user_id and r.app_id=draft.app_id
              and r.thread_id=draft.thread_id
            where draft.org_id=? and draft.user_id=? and draft.id=?
            order by r.started desc,r.id desc limit 1
            """,String.class,me.org(),me.id(),runId.toString());
        if(!runId.toString().equals(latest)) throw bad("这份草稿已失效，请重新申请售后");
        var ticket=new Ticket("TK"+uuid().substring(0,8).toUpperCase(Locale.ROOT),number,reason,System.currentTimeMillis());
        db.update("insert into service_tickets values(?,?,?,?,?,?,?)",me.org(),me.id(),number,runId.toString(),
            ticket.number(),reason,ticket.created());
        return ticket;
    }
}
