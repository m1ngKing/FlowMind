package dev.flowmind;

import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/collaborations")
class CollaborationApi {
    record Request(String source,String focus) {}
    record Input(WeeklyReports.Stats stats,String focus) {}
    record Step(String role,int round,String mode,String output,String decision) {}
    record Result(boolean approved,List<Step> steps) {}
    record Run(String id,long created,String source,Input input,Result result) {}
    private final JdbcTemplate db;
    private final Workspace store;
    private final WeeklyReports weekly;
    private final RestClient ai;

    CollaborationApi(JdbcTemplate db,Workspace store,WeeklyReports weekly,@Value("${ai.base-url}") String url) {
        this.db=db;
        this.store=store;
        this.weekly=weekly;
        this.ai=Engine.client(url);
    }

    @GetMapping
    List<Run> history() {
        return db.query("select payload from collaborations where org_id=? order by created desc,id limit 20",
            (r,i)->store.decode(r.getString(1),Run.class),current().org());
    }

    @PostMapping
    Run create(@RequestBody Request request) {
        var now=Instant.now();
        var org=current().org();
        if(request.focus()==null || !List.of("auto","support","marketing").contains(request.focus()))
            throw bad("请选择分析重点");
        WeeklyReports.Stats stats;
        if("sample".equals(request.source())) stats=new WeeklyReports.Stats(5,3,12,4,3,120,18);
        else if("current".equals(request.source())) {
            long start=WeeklyReports.monday(now).atStartOfDay(WeeklyReports.ZONE).toInstant().toEpochMilli();
            stats=weekly.totals(org,start,now.toEpochMilli()+1);
        } else throw bad("请选择数据来源");
        boolean tickets=stats.active()+stats.waiting()+stats.resolved()>0;
        boolean marketing=stats.campaigns()>0;
        if((!tickets && !marketing) || (!tickets && "support".equals(request.focus())) ||
            (!marketing && "marketing".equals(request.focus())))
            throw bad("本周暂无对应记录，请调整分析重点或选择示例数据。");
        var input=new Input(stats,request.focus());
        Result result;
        try {
            result=ai.post().uri("/collaborations").body(input).retrieve().body(Result.class);
        } catch(RestClientException failure) {
            throw invalid();
        }
        if(!valid(result)) throw invalid();
        var run=new Run(uuid(),now.toEpochMilli(),request.source(),input,result);
        db.update("insert into collaborations values(?,?,?,?)",org,run.id(),run.created(),store.encode(run));
        return run;
    }

    static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,"协作未完成，请检查 AI 服务后重试。历史记录已保留。");
    }

    static boolean valid(Result result) {
        if(result==null || result.steps()==null) return false;
        int n=result.steps().size();
        if(n<3 || n>7 || n%2==0 || (!result.approved() && n!=7)) return false;
        for(int i=0;i<n;i++) {
            var step=result.steps().get(i);
            String role=i==0?"analyst":i%2==1?"writer":"reviewer";
            String decision=i==0 || i%2==1?"":i==n-1 && result.approved()?"approve":"revise";
            if(step==null || !role.equals(step.role()) || step.round()!=(i+1)/2 ||
                !decision.equals(step.decision()) || step.output()==null || step.output().isBlank() ||
                step.output().length()>1200 || !("model".equals(step.mode()) || "rules".equals(step.mode()))) return false;
        }
        return true;
    }
}
