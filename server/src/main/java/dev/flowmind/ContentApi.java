package dev.flowmind;

import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/content")
class ContentApi {
    static final Set<String> CHANNELS = Set.of("小红书","朋友圈","商品详情页");
    static final Set<String> TONES = Set.of("自然亲切","简洁专业","轻松活泼");
    record Brief(String product,String facts,String audience,String tone,List<String> channels) {}
    record Item(String channel,String title,String body) {}
    record Generated(String mode,Integer tokens,List<Item> items) {}
    record Draft(String id,Brief brief,List<Item> items,String mode,int revision,long updated) {}
    record Summary(String id,String product,long updated) {}
    record Edit(int revision,List<Item> items) {}
    record Mode(String mode) {}
    private final ContentDrafts drafts;
    private final RestClient ai;

    ContentApi(ContentDrafts drafts,@Value("${ai.base-url}") String url) {
        this.drafts=drafts;
        this.ai=Engine.client(url);
    }

    private static String field(String value,int max,String name) {
        String text=required(value,max,name);
        if(text.indexOf(0)>=0) throw bad(name+"包含无效字符");
        return text;
    }

    static List<Item> checkItems(List<Item> items,List<String> channels) {
        if(items==null || items.size()!=channels.size()) throw bad("请保留全部渠道的文案");
        var result=new ArrayList<Item>();
        for(int i=0;i<items.size();i++) {
            Item it=items.get(i);
            if(it==null || !channels.get(i).equals(it.channel())) throw bad("草稿渠道不匹配");
            result.add(new Item(it.channel(),field(it.title(),100,"标题"),field(it.body(),1600,"正文")));
        }
        return result;
    }

    @GetMapping("/mode")
    Mode mode() {
        try {
            var mode=ai.get().uri("/content/mode").retrieve().body(Mode.class);
            if(mode!=null && ("local".equals(mode.mode()) || "model".equals(mode.mode()))) return mode;
        } catch(RestClientException ignored) {}
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"无法读取生成模式，请检查 AI 服务");
    }

    @PostMapping
    Draft generate(@RequestBody Brief input) {
        var channels=input.channels();
        if(channels==null || channels.isEmpty() || channels.size()>3 ||
            channels.stream().anyMatch(c->c==null || !CHANNELS.contains(c)) ||
            new HashSet<>(channels).size()!=channels.size()) throw bad("请选择 1 至 3 个不同渠道");
        if(input.tone()==null || !TONES.contains(input.tone())) throw bad("请选择有效的语气");
        var brief=new Brief(field(input.product(),60,"商品名称"),field(input.facts(),500,"商品卖点"),
            input.audience()==null || input.audience().isBlank()?"":field(input.audience(),80,"目标人群"),
            input.tone(),channels);
        long start=System.currentTimeMillis();
        Generated result;
        try {
            var data=ai.post().uri("/content").body(brief).retrieve().body(Generated.class);
            if(data==null || data.mode()==null || !Set.of("local","model","filtered","mixed").contains(data.mode()) ||
                (data.tokens()!=null && data.tokens()<0)) throw bad("生成结果无效");
            result=new Generated(data.mode(),data.tokens(),checkItems(data.items(),channels));
        } catch(RestClientException | ResponseStatusException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"文案生成未完成，请检查 AI 服务后重试。已有草稿未改变。");
        }
        // Do not keep a database transaction open while awaiting the model.
        return drafts.create(brief,result,start);
    }

    @GetMapping
    List<Summary> list(@RequestParam(defaultValue="0") int offset) {
        if(offset<0) throw bad("分页参数无效");
        return drafts.list(offset);
    }

    @GetMapping("/{id}")
    Draft get(@PathVariable UUID id) { return drafts.get(id.toString()); }

    @PutMapping("/{id}")
    Draft save(@PathVariable UUID id,@RequestBody Edit edit) { return drafts.save(id.toString(),edit); }
}

@Service
class ContentDrafts {
    private final JdbcTemplate db;
    private final Workspace store;
    private final ApplicationEventPublisher events;

    ContentDrafts(JdbcTemplate db,Workspace store,ApplicationEventPublisher events) {
        this.db=db;
        this.store=store;
        this.events=events;
    }

    @Transactional
    public ContentApi.Draft create(ContentApi.Brief brief,ContentApi.Generated result,long start) {
        var actor=current();
        String id=uuid();
        long now=System.currentTimeMillis(), elapsed=Math.max(0,now-start);
        var reply=result.items().stream().map(it->"【"+it.channel()+"】"+it.title()+"\n"+it.body())
            .collect(Collectors.joining("\n\n"));
        var steps=List.of(new Step("多平台文案生成",String.join("、",brief.channels()),elapsed));
        var answer=new Answer(reply,"","content-"+result.mode(),steps,result.tokens());
        var run=new Run(id,"copy",id,start,elapsed,brief.product()+"\n"+brief.facts(),answer,null,0,null,false);
        store.save(actor.org(),actor.id(),run);
        db.update("""
            insert into content_drafts(org_id,user_id,id,product,brief,drafts,generation_mode,revision,updated)
            values(?,?,?,?,?,?,?,1,?)
            """,actor.org(),actor.id(),id,brief.product(),store.encode(brief),store.encode(result.items()),result.mode(),now);
        events.publishEvent(new RunMetrics.Completed("SUCCEEDED",elapsed,result.tokens(),steps));
        return new ContentApi.Draft(id,brief,result.items(),result.mode(),1,now);
    }

    List<ContentApi.Summary> list(int offset) {
        return db.query("""
            select id,product,updated from content_drafts where org_id=? and user_id=?
            order by updated desc,id limit 20 offset ?
            """,(r,i)->new ContentApi.Summary(r.getString(1),r.getString(2),r.getLong(3)),
            current().org(),current().id(),offset);
    }

    ContentApi.Draft get(String id) {
        return db.query("""
            select brief,drafts,generation_mode,revision,updated from content_drafts
            where org_id=? and user_id=? and id=?
            """,(r,i)->new ContentApi.Draft(id,store.decode(r.getString(1),ContentApi.Brief.class),
                Arrays.asList(store.decode(r.getString(2),ContentApi.Item[].class)),r.getString(3),
                r.getInt(4),r.getLong(5)),current().org(),current().id(),id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"找不到草稿"));
    }

    @Transactional
    public ContentApi.Draft save(String id,ContentApi.Edit edit) {
        var original=get(id);
        var items=ContentApi.checkItems(edit.items(),original.brief().channels());
        int changed=db.update("""
            update content_drafts set drafts=?,revision=revision+1,updated=?
            where org_id=? and user_id=? and id=? and revision=?
            """,store.encode(items),System.currentTimeMillis(),current().org(),current().id(),id,edit.revision());
        if(changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"另一窗口已更新草稿，请复制当前修改后重新打开。");
        return get(id);
    }
}
