package dev.flowmind;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/campaigns")
class Campaigns {
    record Submission(UUID draft,int revision,String channel,String segment,long scheduled) {}
    record Review(Boolean approve) {}
    record Campaign(String id,String title,String body,String channel,String segment,int audience,
                    long scheduled,String state,int reached,int clicks) {}
    record Segment(String name,int count) {}
    record Board(List<Segment> segments,List<Campaign> campaigns) {}
    // Synthetic members only. Every tenth profile has opted out.
    record Member(int number,int orders,int inactiveDays) {}
    static final List<Member> members=IntStream.rangeClosed(1,60).filter(i->i%10!=0)
        .mapToObj(i->new Member(i,i%4,i*7%90)).toList();
    static final List<String> groups=List.of("全部订阅者","未购买","复购客户","沉默 30 天以上");
    static List<Member> audience(String name) {
        if(name==null || !groups.contains(name)) throw bad("请选择客户分群");
        return members.stream().filter(m->switch(name) {
            case "未购买" -> m.orders()==0;
            case "复购客户" -> m.orders()>=2;
            case "沉默 30 天以上" -> m.inactiveDays()>=30;
            default -> true;
        }).toList();
    }

    private final JdbcTemplate db;
    private final ContentDrafts drafts;
    private final java.util.Optional<CampaignQueue> queue;

    Campaigns(JdbcTemplate db,ContentDrafts drafts,java.util.Optional<CampaignQueue> queue) {
        this.db=db;
        this.drafts=drafts;
        this.queue=queue;
    }

    @GetMapping
    Board board() {
        var segments=groups.stream().map(g->new Segment(g,audience(g).size())).toList();
        return new Board(segments,db.query("""
            select id,title,body,channel,segment,audience,scheduled,state,reached,clicks
            from campaigns where org_id=? order by created desc
            """,(r,i)->new Campaign(r.getString(1),r.getString(2),r.getString(3),r.getString(4),
                r.getString(5),r.getInt(6),r.getLong(7),r.getString(8),r.getInt(9),r.getInt(10)),current().org()));
    }

    @PostMapping
    java.util.Map<String,String> submit(@RequestBody Submission request) {
        if(request.draft()==null) throw bad("请选择个人草稿");
        var draft=drafts.get(request.draft().toString());
        if(request.revision()!=draft.revision()) throw conflict();
        var item=draft.items().stream().filter(i->i.channel().equals(request.channel()))
            .findFirst().orElseThrow(()->bad("草稿中没有该渠道"));
        int count=audience(request.segment()).size();
        long now=System.currentTimeMillis(), due=request.scheduled()==0?now:request.scheduled();
        if(due<now) throw bad("请设置未来的时间或选择审核后立即执行");
        String id=uuid();
        db.update("""
            insert into campaigns(id,org_id,creator,title,body,channel,segment,audience,created,scheduled,next_attempt,state)
            values(?,?,?,?,?,?,?,?,?,?,?,'PENDING')
            """,id,current().org(),current().id(),item.title(),item.body(),item.channel(),request.segment(),
            count,now,due,due);
        return java.util.Map.of("id",id);
    }

    private ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT,"草稿或审核状态已变化，请刷新后重试");
    }

    @PostMapping("/{id}/review")
    void review(@PathVariable UUID id,@RequestBody Review review) {
        if(review.approve()==null) throw bad("请明确审核结果");
        if(db.update("""
            update campaigns set state=?,reviewer=? where org_id=? and id=? and state='PENDING'
            """,review.approve()?"READY":"REJECTED",current().id(),current().org(),id.toString())!=1)
            throw conflict();
    }

    @Scheduled(fixedDelay=2000)
    void dispatch() {
        long now=System.currentTimeMillis();
        for(String id:db.queryForList("""
            select id from campaigns where state='READY' and next_attempt<=? order by next_attempt limit 20
            """,String.class,now)) {
            if(db.update("""
                update campaigns set next_attempt=? where id=? and state='READY' and next_attempt<=?
                """,now+60000,id,now)!=1) continue;
            if(queue.isEmpty()) simulate(id);
            else try {
                queue.get().send(id);
            } catch(org.springframework.amqp.AmqpException e) {
                org.slf4j.LoggerFactory.getLogger(Campaigns.class).warn("Campaign queued for retry: {}",id);
                break;
            }
        }
    }

    void simulate(String id) {
        for(String group:db.queryForList("""
            select segment from campaigns where id=? and state='READY' and scheduled<=?
            """,String.class,id,System.currentTimeMillis())) {
            int reached=0,clicks=0;
            for(var member:audience(group)) {
                // Stable simulated outcomes for redelivery. No platform or contact API.
                int score=Math.floorMod((id+":"+member.number()).hashCode(),100);
                if(score<90) reached++;
                if(score<20) clicks++;
            }
            db.update("""
                update campaigns set state='DONE',reached=?,clicks=? where id=? and state='READY'
                """,reached,clicks,id);
        }
    }
}

@org.springframework.stereotype.Service
@ConditionalOnProperty(name="flowmind.rabbit.enabled",havingValue="true")
class CampaignQueue {
    static final String NAME="flowmind.campaign.simulate.v1";
    private final RabbitTemplate rabbit;
    CampaignQueue(RabbitTemplate rabbit) { this.rabbit=rabbit; }
    void send(String id) { rabbit.convertAndSend("",NAME,id); }
}

@Configuration
@ConditionalOnProperty(name="flowmind.rabbit.enabled",havingValue="true")
class CampaignListener {
    @Bean org.springframework.amqp.core.Queue campaignQueueBinding() {
        return new org.springframework.amqp.core.Queue(CampaignQueue.NAME,true);
    }
    @RabbitListener(queues=CampaignQueue.NAME)
    public void receive(String id) { campaigns.simulate(UUID.fromString(id).toString()); }
    private final Campaigns campaigns;
    CampaignListener(Campaigns campaigns) { this.campaigns=campaigns; }
}
