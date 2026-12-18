package dev.flowmind;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/analytics")
class AnalyticsApi {
    record Question(String question) {}
    record Plan(String report, int days, String mode) {}
    record Row(String label,long count,long reached,long clicks) {}
    record Result(Plan plan,long since,long until,String sql,List<Row> rows) {}
    private final RestClient ai;
    private final AnalyticsReader reader;

    AnalyticsApi(@Value("${ai.base-url}") String url, AnalyticsReader reader) {
        ai=Engine.client(url);
        this.reader=reader;
    }

    @PostMapping
    Result analyze(@RequestBody Question request) {
        String text=required(request.question(),200,"分析问题");
        Plan plan;
        try {
            plan=ai.post().uri("/analytics/plan").body(new Question(text)).retrieve().body(Plan.class);
        } catch(RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"分析服务暂不可用，请稍后重试");
        }
        if(plan==null || plan.report()==null || !List.of(0,7,30).contains(plan.days()) ||
           !("model".equals(plan.mode()) || "rules".equals(plan.mode()))) throw bad("无法识别分析范围");
        return reader.read(plan);
    }
}

@Service
class AnalyticsReader {
    private final JdbcTemplate db;
    AnalyticsReader(JdbcTemplate db) { this.db=db; }
    private static final String FILTER=" where org_id=? and created>=? and created<=? ";
    private static final Map<String,String> SQL=Map.of(
        "tickets","select state,count(*),0,0 from service_tickets"+FILTER+"and state<>'LOCAL' group by state",
        "campaigns","select state,count(*),0,0 from campaigns"+FILTER+"group by state",
        "channels",performance("channel"),
        "segments",performance("segment"));
    private static String performance(String dimension) {
        return "select "+dimension+",count(*),sum(reached),sum(clicks) from campaigns"+FILTER+
            "and state='DONE' group by "+dimension;
    }
    private static final Map<String,String> LABELS=Map.of("WAITING","待接单","ACTIVE","处理中",
        "RESOLVED","已办结","PENDING","待审核","READY","等待执行","DONE","模拟完成","REJECTED","已驳回");

    @Transactional(readOnly=true)
    public AnalyticsApi.Result read(AnalyticsApi.Plan plan) {
        String sql=SQL.get(plan.report());
        if(sql==null) throw bad("暂不支持这个问题，请参考示例。时间范围支持近 7 天、近 30 天或全部。");
        sql+=" order by 2 desc,1";
        long until=System.currentTimeMillis(), since=plan.days()==0?0:until-plan.days()*86400000L;
        var rows=db.query(sql,(r,i)->new AnalyticsApi.Row(LABELS.getOrDefault(r.getString(1),r.getString(1)),
            r.getLong(2),r.getLong(3),r.getLong(4)),Actor.current().org(),since,until);
        return new AnalyticsApi.Result(plan,since,until,sql,rows);
    }
}
