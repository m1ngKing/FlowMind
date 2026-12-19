package dev.flowmind;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/weekly")
class WeeklyApi {
    record Request(String period) {}
    record Schedule(Boolean enabled) {}
    record Board(Long next,List<WeeklyReports.Report> reports) {}
    private final WeeklyReports service;

    WeeklyApi(WeeklyReports service) { this.service=service; }

    @GetMapping
    Board board() {
        String org=current().org();
        return new Board(service.next(org),service.history(org));
    }

    @PostMapping
    WeeklyReports.Report generate(@RequestBody Request request) {
        if(!"current".equals(request.period()) && !"previous".equals(request.period()))
            throw bad("请选择本周或上周");
        return service.generate(current().org(),"previous".equals(request.period()),Instant.now(),null);
    }

    @PutMapping("/schedule")
    Schedule configure(@RequestBody Schedule schedule) {
        if(schedule.enabled()==null) throw bad("请选择是否自动生成");
        service.configure(current().org(),schedule.enabled(),Instant.now());
        return schedule;
    }
}

@Service
class WeeklyReports {
    record Stats(long waiting,long active,long resolved,long campaigns,long completed,long reached,long clicks) {}
    record Note(String summary,String action) {}
    record Report(String id,String start,String end,long generated,boolean automatic,Stats stats,
                  String summary,String action,boolean ai) {}
    record Due(String org,long time) {}
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Workspace store;
    private final RestClient ai;
    private final AtomicBoolean running=new AtomicBoolean();

    WeeklyReports(JdbcTemplate db,TransactionTemplate tx,Workspace store,@Value("${ai.base-url}") String url) {
        this.db=db;
        this.tx=tx;
        this.store=store;
        this.ai=Engine.client(url);
    }

    static LocalDate monday(Instant now) {
        return now.atZone(ZONE).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    static long nextMonday(Instant now) {
        var due=monday(now).atTime(9,0).atZone(ZONE);
        return (due.toInstant().isAfter(now)?due:due.plusWeeks(1)).toInstant().toEpochMilli();
    }

    Long next(String org) {
        return db.queryForList("select due_at from weekly_schedules where org_id=?",Long.class,org)
            .stream().findFirst().orElse(null);
    }

    void configure(String org,boolean enabled,Instant now) {
        tx.executeWithoutResult(status->{
            db.queryForObject("select id from organizations where id=? for update",String.class,org);
            if(!enabled) db.update("delete from weekly_schedules where org_id=?",org);
            else if(next(org)==null) db.update("insert into weekly_schedules values(?,?)",org,nextMonday(now));
        });
    }

    List<Report> history(String org) {
        return db.query("select payload from weekly_reports where org_id=? order by generated desc,id limit 30",
            (r,i)->store.decode(r.getString(1),Report.class),org);
    }

    // Both aggregates share the same statement snapshot. End is exclusive.
    Stats totals(String org,long start,long end) {
        return db.queryForObject("""
            select * from (
                select count(case when state='WAITING' then 1 end),
                       count(case when state='ACTIVE' then 1 end),
                       count(case when state='RESOLVED' then 1 end)
                from service_tickets where org_id=? and created>=? and created<? and state<>'LOCAL'
            ) as t(waiting,active_count,resolved) cross join (
                select count(*),count(case when state='DONE' then 1 end),
                       coalesce(sum(case when state='DONE' then reached else 0 end),0),
                       coalesce(sum(case when state='DONE' then clicks else 0 end),0)
                from campaigns where org_id=? and created>=? and created<?
            ) as c(total,completed,reached,clicks)
            """,(r,i)->new Stats(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),
                r.getLong(6),r.getLong(7)),org,start,end,org,start,end);
    }

    Report generate(String org,boolean previous,Instant now,Long due) {
        LocalDate start=monday(due==null?now:Instant.ofEpochMilli(due)).minusWeeks(previous?1:0);
        long end=Math.min(start.plusWeeks(1).atStartOfDay(ZONE).toInstant().toEpochMilli(),now.toEpochMilli()+1);
        var stats=totals(org,start.atStartOfDay(ZONE).toInstant().toEpochMilli(),end);
        boolean empty=stats.waiting()+stats.active()+stats.resolved()+stats.campaigns()==0;
        Note note=null;
        if(!empty) {
            try {
                note=ai.post().uri("/weekly").body(stats).retrieve().body(Note.class);
            } catch(RestClientException ignored) {
                // A missing model must not prevent archiving verified figures.
            }
        }
        boolean model=note!=null && note.summary()!=null && !note.summary().isBlank() &&
            note.action()!=null && !note.action().isBlank();
        if(!model) {
            String summary=empty?"该时段暂无运营记录。":
                "新增团队工单 "+(stats.waiting()+stats.active()+stats.resolved())+" 单，已办结 "+stats.resolved()+
                " 单。"+(stats.campaigns()>0?"历史模拟活动 "+stats.campaigns()+" 场，其中 "+stats.completed()+" 场已完成模拟。":"");
            note=new Note(summary,empty?"有业务记录后可重新生成。":stats.waiting()+stats.active()>0?
                "优先跟进待接单和处理中工单，并核对回复进度。":"复核已完成事项，整理下周工作清单。");
        }
        var report=new Report(uuid(),start.toString(),Instant.ofEpochMilli(end-1).atZone(ZONE).toLocalDate().toString(),
            now.toEpochMilli(),due!=null,stats,note.summary(),note.action(),model);
        tx.executeWithoutResult(status->{
            if(due!=null && db.update("update weekly_schedules set due_at=? where org_id=? and due_at=?",
                    Instant.ofEpochMilli(due).atZone(ZONE).plusWeeks(1).toInstant().toEpochMilli(),org,due)!=1) return;
            db.update("insert into weekly_reports values(?,?,?,?)",org,report.id(),report.generated(),store.encode(report));
        });
        return report;
    }

    @Scheduled(fixedDelay=30000)
    void dispatch() {
        if(!running.compareAndSet(false,true)) return;
        Thread.startVirtualThread(()->{
            try { runDue(Instant.now()); }
            finally { running.set(false); }
        });
    }

    void runDue(Instant now) {
        for(var job:db.query("select org_id,due_at from weekly_schedules where due_at<=? order by due_at limit 10",
                (r,i)->new Due(r.getString(1),r.getLong(2)),now.toEpochMilli())) {
            try { generate(job.org(),true,now,job.time()); }
            catch(RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(WeeklyReports.class).warn("Weekly generation will retry",failure);
            }
        }
    }
}
