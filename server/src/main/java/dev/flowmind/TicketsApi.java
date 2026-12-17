package dev.flowmind;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api")
class TicketsApi {
    record Confirmation(boolean confirmed,String reason,boolean share) {}
    record Resolution(String reply) {}
    record Ticket(String number,String orderNumber,String reason,long created,String state,long updated,
                  String product,String basis,String requester,String handler,boolean assignedToMe,
                  String reply,String threadId) {}
    private final JdbcTemplate db;
    private final Workspace store;
    TicketsApi(JdbcTemplate db,Workspace store) {
        this.db=db;
        this.store=store;
    }

    private static final String SELECT = """
        select t.*,o.product,u.display_name as requester,h.display_name as handler
        from service_tickets t
        join accounts u on u.org_id=t.org_id and u.id=t.user_id
        left join accounts h on h.org_id=t.org_id and h.id=t.handler_id
        left join service_orders o on o.org_id=t.org_id and o.user_id=t.user_id and o.order_no=t.order_no
        where t.org_id=?
        """;

    private List<Ticket> tickets(String filter,Object... args) {
        var me=current();
        return db.query(SELECT+filter,(r,i)->new Ticket(r.getString("ticket_no"),r.getString("order_no"),
            r.getString("reason"),r.getLong("created"),r.getString("state"),r.getLong("updated"),
            r.getString("product"),r.getString("basis"),r.getString("requester"),r.getString("handler"),
            me.id().equals(r.getString("handler_id")),r.getString("reply"),
            me.id().equals(r.getString("user_id"))?r.getString("thread_id"):null),args);
    }

    @GetMapping("/tickets")
    List<Ticket> list() {
        return tickets(" and t.user_id=? order by t.updated desc",current().org(),current().id());
    }

    @GetMapping("/desk/tickets")
    List<Ticket> queue() {
        return tickets(" and t.state<>'LOCAL' order by t.updated desc",current().org());
    }

    private Ticket shared(String number) {
        return tickets(" and t.ticket_no=? and t.state<>'LOCAL'",current().org(),number).getFirst();
    }

    @PostMapping("/tickets/{runId}/confirm")
    @Transactional
    public Ticket confirm(@PathVariable UUID runId,@RequestBody Confirmation request) {
        if(!request.confirmed()) throw bad("请先确认申请");
        var reason=required(request.reason(),500,"申请说明");
        var me=current();
        record Draft(String thread,Answer answer) {}
        var draft=db.query("""
            select thread_id,result from runs where org_id=? and user_id=? and id=? and app_id='support' and failure is null
            """,(r,i)->new Draft(r.getString(1),store.decode(r.getString(2),Answer.class)),
            me.org(),me.id(),runId.toString()).stream().findFirst().orElseThrow(()->bad("没有可确认的申请"));
        var action=draft.answer().action();
        if(action==null || !Set.of("prepare_ticket","handoff","review_order").contains(action.tool()))
            throw bad("这条消息没有待确认的工单");
        if(!request.share() && !"prepare_ticket".equals(action.tool())) throw bad("请确认转交企业客服");
        String order=action.number().isBlank()?null:action.number();
        if(order==null && !"handoff".equals(action.tool())) throw bad("请先核对订单");
        // One order across threads, or one general consultation per thread, scoped to the requester.
        String scope=order==null?"thread:"+draft.thread():order;
        db.queryForObject("select id from accounts where org_id=? and id=? for update",String.class,me.org(),me.id());
        if(order!=null && db.query("""
            select order_no from service_orders where org_id=? and user_id=? and order_no=?
            """,(r,i)->r.getString(1),me.org(),me.id(),order).isEmpty()) throw Orders.missing();
        var existing=tickets(" and t.user_id=? and t.scope_key=?",me.org(),me.id(),scope);
        if(!existing.isEmpty()) return existing.getFirst();
        var latest=db.queryForObject("""
            select id from runs where org_id=? and user_id=? and app_id='support' and thread_id=?
            order by started desc,id desc limit 1
            """,String.class,me.org(),me.id(),draft.thread());
        if(!runId.toString().equals(latest)) throw bad("这份草稿已失效，请重新申请");
        String number="TK"+uuid().substring(0,8).toUpperCase(Locale.ROOT);
        long now=System.currentTimeMillis();
        db.update("""
            insert into service_tickets(org_id,user_id,ticket_no,run_id,thread_id,scope_key,order_no,reason,basis,created,updated,state)
            values(?,?,?,?,?,?,?,?,?,?,?,?)
            """,me.org(),me.id(),number,runId.toString(),draft.thread(),scope,order,reason,
            Objects.toString(action.basis(),""),now,now,request.share()?"WAITING":"LOCAL");
        return tickets(" and t.user_id=? and t.ticket_no=?",me.org(),me.id(),number).getFirst();
    }

    @PostMapping("/tickets/{number}/share")
    @Transactional
    public Ticket share(@PathVariable String number,@RequestBody Confirmation request) {
        if(!request.confirmed()) throw bad("请确认将原工单转交企业客服");
        var me=current();
        db.update("""
            update service_tickets set state='WAITING',updated=?
            where org_id=? and user_id=? and ticket_no=? and state='LOCAL'
            """,System.currentTimeMillis(),me.org(),me.id(),number);
        return tickets(" and t.user_id=? and t.ticket_no=?",me.org(),me.id(),number).stream()
            .findFirst().orElseThrow(()->bad("找不到本人工单"));
    }

    private void changed(int count) {
        if(count!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"工单已变化或不可操作，请刷新列表");
    }

    @PostMapping("/desk/tickets/{number}/claim")
    @Transactional
    public Ticket claim(@PathVariable String number) {
        changed(db.update("""
            update service_tickets set state='ACTIVE',handler_id=?,updated=?
            where org_id=? and ticket_no=? and state='WAITING'
            """,current().id(),System.currentTimeMillis(),current().org(),number));
        return shared(number);
    }

    @PostMapping("/desk/tickets/{number}/release")
    @Transactional
    public Ticket release(@PathVariable String number) {
        changed(db.update("""
            update service_tickets set state='WAITING',handler_id=null,updated=?
            where org_id=? and ticket_no=? and state='ACTIVE' and (handler_id=? or ?)
            """,System.currentTimeMillis(),current().org(),number,current().id(),current().role()==Actor.Role.OWNER));
        return shared(number);
    }

    @PostMapping("/desk/tickets/{number}/resolve")
    @Transactional
    public Ticket resolve(@PathVariable String number,@RequestBody Resolution request) {
        changed(db.update("""
            update service_tickets set state='RESOLVED',reply=?,updated=?
            where org_id=? and ticket_no=? and state='ACTIVE' and handler_id=?
            """,required(request.reply(),1000,"处理回复"),System.currentTimeMillis(),current().org(),number,current().id()));
        // Commit the notification intent and the reply together, without waiting for the broker.
        db.update("""
            insert into ticket_notifications(event_id,org_id,user_id,ticket_no,created,next_attempt)
            select ?,org_id,user_id,ticket_no,updated,updated from service_tickets where org_id=? and ticket_no=?
            """,uuid(),current().org(),number);
        return shared(number);
    }
}
