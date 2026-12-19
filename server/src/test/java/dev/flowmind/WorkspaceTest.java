package dev.flowmind;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static dev.flowmind.Domain.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:workspace")
@AutoConfigureMockMvc
@org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
class WorkspaceTest {
    static HttpServer ai;
    static final ObjectMapper json = new ObjectMapper();
    @Autowired MockMvc mvc;
    @Autowired Workspace store;
    @Autowired WorkflowLog log;
    @Autowired NotificationDelivery delivery;
    @Autowired NotificationOutbox outbox;
    @Autowired io.micrometer.core.instrument.MeterRegistry metrics;
    static final java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger();
    @Autowired JdbcTemplate db;
    private UsernamePasswordAuthenticationToken owner;

    @BeforeEach void workspace() {
        var actor=new Actor(uuid(),uuid(),"test@example.invalid","Test","Example",Actor.Role.OWNER,0);
        owner=UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of(new SimpleGrantedAuthority("ROLE_OWNER")));
        db.update("insert into organizations values(?,?)",actor.org(),actor.organization());
        db.update("insert into accounts(id,org_id,display_name,member_role,enabled) values(?,?,?,'OWNER',true)",
            actor.id(),actor.org(),actor.name());
        store.seed(actor.org());
        asOwner();
    }

    @Test void retiredAgentIsNotAvailableInExistingOrNewWorkspaces() {
        assertTrue(Catalog.TEMPLATES.stream().noneMatch(a -> a.id().equals("mail")));
        var actor=Actor.current();
        db.update("update apps set id='mail' where org_id=? and id='translate'",actor.org());
        assertTrue(store.apps().stream().noneMatch(a -> a.id().equals("mail")));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->store.get("mail"));
        assertEquals("chat",store.get("chat").id());
    }

    private void asOwner(){SecurityContextHolder.getContext().setAuthentication(owner);}

    @DynamicPropertySource
    static void stub(DynamicPropertyRegistry props) throws IOException {
        ai = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        ai.createContext("/collaborations", exchange -> {
            try(exchange) {
                var input=json.readTree(exchange.getRequestBody());
                boolean approved=!"marketing".equals(input.get("focus").asText());
                var data=json.writeValueAsBytes(new CollaborationApi.Result(approved,List.of(
                    new CollaborationApi.Step("analyst",0,"model","分析",""),
                    new CollaborationApi.Step("writer",1,"model","初稿",""),
                    new CollaborationApi.Step("reviewer",1,"model","通过","approve"))));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,data.length);
                exchange.getResponseBody().write(data);
            }
        });
        ai.createContext("/analytics/plan", exchange -> {
            try(exchange) {
                String report=json.readTree(exchange.getRequestBody()).get("question").asText();
                var data=json.writeValueAsBytes(new AnalyticsApi.Plan(report,7,"model"));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,data.length);
                exchange.getResponseBody().write(data);
            }
        });
        ai.createContext("/agent/plan", exchange -> {
            try(exchange) {
                var input=json.readTree(exchange.getRequestBody());
                String text=input.path("message").asText();
                String tool=text.contains("人工")?"handoff":text.contains("能退吗")?"review_order":
                    text.contains("物流")?"track_shipment":text.contains("售后")?"prepare_ticket":
                    text.startsWith("FM")?input.path("previous").asText():"knowledge";
                var bytes=json.writeValueAsBytes(Map.of("tool",tool,"method","test","tokens",3));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        ai.createContext("/support", exchange -> {
            try (exchange) {
                var input = json.readTree(exchange.getRequestBody());
                if (exchange.getRequestURI().getPath().equals("/support/stream")) {
                    exchange.getResponseHeaders().set("Content-Type","application/x-ndjson");
                    exchange.sendResponseHeaders(200,0);
                    var out = exchange.getResponseBody();
                    out.write(json.writeValueAsBytes(Map.of("type","delta","text","你好\n世界")));
                    out.write('\n');
                    out.flush();
                    if (!input.path("message").asText().equals("断流")) {
                        out.write(json.writeValueAsBytes(Map.of("type","done","answer",
                            new Answer("你好\n世界","","model",List.of(),12))));
                        out.write('\n');
                    }
                    return;
                }
                if (input.path("message").asText().equals("故障") ||
                    (input.path("message").asText().equals("首次失败") && failures.getAndIncrement()==0)) {
                    exchange.sendResponseHeaders(503,-1);
                    return;
                }
                String result = input.path("previous").asText();
                if (result.isEmpty()) result = "新会话";
                String source=input.path("message").asText().equals("未知政策")?"":"退货条款";
                var bytes = json.writeValueAsBytes(new Answer(result,source,"demo",List.of(),0));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        ai.createContext("/content", exchange -> {
            try(exchange) {
                var input=json.readTree(exchange.getRequestBody());
                String channel=input.path("product").asText().equals("错位")?"朋友圈":"小红书";
                var bytes=json.writeValueAsBytes(Map.of("mode","model","tokens",42,"items",
                    List.of(Map.of("channel",channel,"title","初稿","body","原始正文"))));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        ai.start();
        props.add("ai.base-url",()->"http://127.0.0.1:"+ai.getAddress().getPort());
    }

    @AfterAll static void tearDown() { ai.stop(0); }

    private Run ask(String input, UUID thread, int expected) throws Exception {
        var body = new RunsApi.Question(input,"support",thread,UUID.randomUUID(),false);
        var result = mvc.perform(post("/api/runs").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body))).andExpect(status().is(expected)).andReturn();
        return json.readValue(result.getResponse().getContentAsByteArray(),Run.class);
    }

    private static final String COPY = """
        {"product":"旅行杯","facts":"杯身 350 毫升","tone":"自然亲切","channels":["小红书"]}
        """;

    @Test void comparisonResolvesOnlyLocalCandidatesAndPreservesCosine() {
        var rows=List.of(new Evidence("demo",1,1,1,4,"退货说明",0.49));
        var ids=new java.util.HashMap<String,List<Integer>>();
        for(String method:List.of("dense","bm25","rrf","filtered")) ids.put(method,List.of(0));
        ids.put("baseline",List.of());
        var data=new Knowledge.Ranked(ids,List.of(2.0),List.of(0.032),List.of(4.7));
        var hit=Knowledge.resolve(rows,data).rankings().get("filtered").getFirst();
        assertEquals(4.7,hit.score());
        assertEquals(0.49,hit.evidence().score());
        ids.put("dense",List.of(1));
        assertThrows(org.springframework.web.client.RestClientException.class,()->Knowledge.resolve(rows,data));
    }

    @Test void collaborationRequiresDataAndConsistentReview() throws Exception {
        for(var entry:Map.of("current/auto",400,"sample/marketing",502,"sample/auto",200).entrySet()) {
            String[] pair=entry.getKey().split("/");
            mvc.perform(post("/api/collaborations").with(authentication(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("source",pair[0],"focus",pair[1]))))
                .andExpect(status().is(entry.getValue()));
        }
        mvc.perform(get("/api/collaborations").with(authentication(owner))).andExpect(jsonPath("$.length()").value(1));
        var other=UsernamePasswordAuthenticationToken.authenticated(
            new Actor(uuid(),uuid(),"test@example.invalid","Test","Org",Actor.Role.ADMIN,0),null,owner.getAuthorities());
        mvc.perform(get("/api/collaborations").with(authentication(other))).andExpect(jsonPath("$.length()").value(0));
    }

    @Autowired WeeklyReports weekly;

    @Test void weeklyRollsOverAtShanghaiMondayAndArchivesOnce() {
        String org=Actor.current().org();
        var before=java.time.Instant.parse("2026-12-21T00:59:59Z");
        var due=before.plusSeconds(1);
        weekly.configure(org,true,before);
        assertEquals(due.toEpochMilli(),weekly.next(org));
        weekly.runDue(before);
        assertTrue(weekly.history(org).isEmpty());
        weekly.runDue(due);
        weekly.runDue(due);
        var saved=weekly.history(org);
        assertEquals(1,saved.size());
        assertEquals("2026-12-14",saved.getFirst().start());
        assertEquals("2026-12-20",saved.getFirst().end());
        assertTrue(saved.getFirst().automatic());
        assertFalse(saved.getFirst().ai());
        assertEquals(due.plusSeconds(604800).toEpochMilli(),weekly.next(org));
        weekly.configure(org,false,due);
        assertNull(weekly.next(org));
        weekly.generate(org,true,due,due.toEpochMilli());
        assertEquals(1,weekly.history(org).size());
    }

    @Test void weeklyExcludesOtherTeamsAndOnlyUsesCompletedMetrics() {
        String org=Actor.current().org();
        for(int i=0;i<4;i++) db.update("""
            insert into campaigns(id,org_id,creator,title,body,channel,segment,audience,created,scheduled,next_attempt,state,reached,clicks)
            values(?,?,?,'a','b','朋友圈','复购客户',20,?,0,0,?,10,3)
            """,uuid(),i==2?uuid():org,Actor.current().id(),i==3?200:100,i==1?"REJECTED":"DONE");
        assertEquals(new WeeklyReports.Stats(0,0,0,2,1,10,3),weekly.totals(org,100,200));
        assertTrue(weekly.history(uuid()).isEmpty());
    }

    @Test void analyticsOnlyReadsCompletedActivityInsideOrgAndWindow() throws Exception {
        var org=Actor.current().org();
        long now=System.currentTimeMillis();
        for(int i=0;i<5;i++) db.update("""
            insert into campaigns(id,org_id,creator,title,body,channel,segment,audience,created,scheduled,next_attempt,state,reached,clicks)
            values(?,?,?,'a','b','朋友圈','复购客户',20,?,0,0,?,10,3)
            """,uuid(),i==2?uuid():org,Actor.current().id(),i==3?1:now,i==4?"PENDING":"DONE");
        mvc.perform(post("/api/analytics").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"question\":\"channels\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.rows[0].count").value(2)).andExpect(jsonPath("$.rows[0].reached").value(20))
            .andExpect(jsonPath("$.rows[0].clicks").value(6));
        mvc.perform(post("/api/analytics").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"question\":\"outside_catalog\"}")).andExpect(status().isBadRequest());
    }

    @Autowired Campaigns campaigns;

    @Test void campaignRequiresReviewAndCannotRunEarlyOrTwice() throws Exception {
        var draft=mvc.perform(post("/api/content").with(authentication(owner)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(COPY)).andReturn().getResponse();
        var id=UUID.fromString(json.readTree(draft.getContentAsByteArray()).get("id").asText());
        asOwner();
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->campaigns.submit(new Campaigns.Submission(id,2,"小红书","未购买",0)));
        String key=campaigns.submit(new Campaigns.Submission(id,1,"小红书","全部订阅者",
            System.currentTimeMillis()+60000)).get("id");
        campaigns.simulate(key);
        assertEquals("PENDING",campaigns.board().campaigns().get(0).state());
        campaigns.review(UUID.fromString(key),new Campaigns.Review(true));
        campaigns.simulate(key);
        assertEquals("READY",campaigns.board().campaigns().get(0).state());
        db.update("update campaigns set scheduled=0 where id=?",key);
        campaigns.simulate(key);
        var done=campaigns.board().campaigns().get(0);
        assertEquals(54,done.audience());
        assertEquals("DONE",done.state());
        campaigns.simulate(key);
        assertEquals(done,campaigns.board().campaigns().get(0));
    }

    @Test void draftsArePrivateVersionedAndLeaveGenerationIntact() throws Exception {
        var data=mvc.perform(post("/api/content").with(authentication(owner)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(COPY)).andExpect(status().isOk())
            .andExpect(jsonPath("$.revision").value(1)).andReturn().getResponse().getContentAsByteArray();
        String id=json.readTree(data).get("id").asText(), path="/api/content/"+id;
        String edit="""
            {"revision":1,"items":[{"title":"手动修改","channel":"小红书","body":"轻装出发"}]}
            """;
        mvc.perform(put(path).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(edit)).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        mvc.perform(put(path).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(edit)).andExpect(status().isConflict());
        mvc.perform(get(path).with(authentication(owner))).andExpect(jsonPath("$.items[0].title").value("手动修改"));
        asOwner();
        assertTrue(store.history(id).answer().reply().contains("原始正文"));
        assertEquals(42,store.history(id).answer().tokens());
        var actor=Actor.current();
        for(String org:List.of(actor.org(),uuid())) {
            var other=UsernamePasswordAuthenticationToken.authenticated(
                new Actor(uuid(),org,"member@example.invalid","Member","Org",Actor.Role.ADMIN,0),null,owner.getAuthorities());
            mvc.perform(get(path).with(authentication(other))).andExpect(status().isNotFound());
            mvc.perform(get("/api/content").with(authentication(other))).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(put(path).with(authentication(other)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(edit)).andExpect(status().isNotFound());
        }
    }

    @Test void invalidBriefAndWrongChannelDoNotCreateDrafts() throws Exception {
        for(String data:List.of(COPY.replace("旅行杯"," "),COPY.replace("小红书","未知"),
            COPY.replace("小红书","小红书\",\"小红书"),COPY.replace("自然亲切","未知")))
            mvc.perform(post("/api/content").with(authentication(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(data)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/content").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(COPY.replace("旅行杯","错位"))).andExpect(status().isBadGateway());
        mvc.perform(get("/api/content").with(authentication(owner))).andExpect(jsonPath("$.length()").value(0));
        asOwner();
        assertTrue(store.runs().isEmpty());
    }

    @Test void persistsSuccessAndFailureButRejectsBlank() throws Exception {
        int before = store.runs().size();
        mvc.perform(post("/api/runs").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"message\":\"   \"}")).andExpect(status().isBadRequest());
        var thread = UUID.randomUUID();
        assertEquals("新会话",ask("怎么退货",thread,200).answer().reply());
        assertTrue(ask("那需要什么条件",thread,200).answer().reply().contains("怎么退货"));
        assertEquals("新会话",ask("那需要什么条件",UUID.randomUUID(),200).answer().reply());
        assertTrue(ask("故障",thread,502).error().contains("AI 服务"));
        asOwner();
        assertEquals(before+4,store.runs().size());
        mvc.perform(get("/api/workspace").with(authentication(owner)).with(csrf())).andExpect(status().isOk())
            .andExpect(jsonPath("$.runs[0].answer.steps[0].elapsedMs").isNumber());
    }

    @Test void streamsDeltasThenCommitsAndNeverAcceptsTruncatedOutput() throws Exception {
        for (String input : List.of("普通对话","断流")) {
            var question = new RunsApi.Question(input,"chat",UUID.randomUUID(),UUID.randomUUID(),false);
            String body = mvc.perform(post("/api/runs/stream").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(question))).andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                    .andReturn().getResponse().getContentAsString();
            assertTrue(body.startsWith("event: start"));
            assertTrue(body.contains("event: delta\ndata: {\"text\":\"你好\\n世界\"}\n\n"));
            var run = json.readValue(body.split("event: done\ndata: ")[1], Run.class);
            asOwner();
            assertEquals(run,store.runs().getFirst());
            if (input.equals("断流")) {
                assertTrue(run.error().contains("中断"));
                assertTrue(run.answer().reply().isEmpty());
                assertTrue(store.recent("chat",run.threadId()).isEmpty());
            } else {
                assertNull(run.error());
                assertEquals(12,run.answer().tokens());
            }
        }
    }

    @Test void ordersDependenciesAndRejectsCycles() {
        var a = new Node("a","stats","",List.of(),0,0);
        var b = new Node("b","format","结果：{{input}}",List.of("a"),10,0);
        assertEquals(List.of(a,b),Engine.order(List.of(b,a)));
        var cycle = new Node("a","stats","",List.of("b"),0,0);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->Engine.order(List.of(b,cycle)));
    }

    @Test void missingNumberFollowUpAndExplicitIdempotentTicket() throws Exception {
        var data=mvc.perform(post("/api/orders/examples").with(authentication(owner)).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse();
        String number=json.readTree(data.getContentAsByteArray()).get(0).get("number").asText();
        var thread=UUID.randomUUID();
        assertTrue(ask("查物流",thread,200).answer().reply().contains("订单号"));
        var shipment=ask(number,thread,200);
        assertTrue(shipment.answer().reply().contains("模拟运单号"));
        assertEquals("",ask("申请售后",UUID.randomUUID(),200).answer().action().number());
        var draft=ask("申请售后",thread,200);
        assertEquals(number,draft.answer().action().number());
        var otherThread=UUID.randomUUID();
        var expired=ask("申请售后 "+number,otherThread,200);
        ask("换个问题",otherThread,200);
        var path="/api/tickets/"+draft.id()+"/confirm";
        var payload=json.writeValueAsBytes(Map.of("confirmed",true,"reason","缺少配件"));
        mvc.perform(post("/api/tickets/"+expired.id()+"/confirm").with(authentication(owner)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isBadRequest());
        for(String url:List.of(path,"/api/tickets/"+shipment.id()+"/confirm"))
            mvc.perform(post(url).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(url.equals(path)?"{}":new String(payload,java.nio.charset.StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/tickets").with(authentication(owner))).andExpect(jsonPath("$").isEmpty());
        for(int i=0;i<2;i++)
            mvc.perform(post(path).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(payload)).andExpect(status().isOk()).andExpect(jsonPath("$.orderNumber").value(number));
        mvc.perform(get("/api/tickets").with(authentication(owner))).andExpect(jsonPath("$.length()").value(1));
    }

    private Run run(Object input,int statusCode) throws Exception {
        var response = mvc.perform(post("/api/runs").with(authentication(owner)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input)))
            .andExpect(status().is(statusCode)).andReturn().getResponse();
        asOwner();
        return statusCode==400 ? null : json.readValue(response.getContentAsByteArray(),Run.class);
    }

    @Test void skipsInactiveBranchAndItsDescendants() throws Exception {
        var graph = List.of(new Node("c","condition","紧急,故障",List.of(),0,0),
            new Node("a","format","优先 {{input}}",List.of("c"),0,0,Map.of("c",true)),
            new Node("b","stats","",List.of("c"),0,0,Map.of("c",false)),
            new Node("d","format","普通 {{input}}",List.of("b"),0,0),
            new Node("e","merge","",List.of("a","d"),0,0));
        db.update("update apps set graph=? where org_id=? and id='sales'",store.encode(graph),Actor.current().org());
        var hit = run(Map.of("appId","sales","message","故障"),200);
        assertEquals("优先 故障",hit.answer().reply());
        assertEquals(2,hit.answer().steps().stream().filter(s->"skipped".equals(s.status())).count());
        var miss = run(Map.of("appId","sales","message","1,2"),200);
        assertTrue(miss.answer().reply().startsWith("普通 共 2 项"));
    }

    @Test void retryOnlyFailedNodesWithOriginalPublishedVersion() throws Exception {
        failures.set(0);
        String org = Actor.current().org();
        var graph = List.of(new Node("a","format","原始输出",List.of(),0,0),
            new Node("b","generate","概括",List.of(),0,0),
            new Node("end","merge","",List.of("a","b"),0,0));
        db.update("update apps set graph=? where org_id=? and id='sales'",store.encode(graph),org);
        store.publish("sales");
        var failed = run(Map.of("appId","sales","message","首次失败","published",true),502);
        assertTrue(failed.resumable());
        db.update("update apps set graph=? where org_id=? and id='sales'",store.encode(store.get("report").nodes()),org);
        store.publish("sales");
        run(Map.of("resumeFrom",failed.id(),"message","篡改"),400);
        var request = Map.of("resumeFrom",failed.id());
        var resumed = run(request,200);
        assertEquals(1,resumed.version());
        assertEquals("原始输出\n新会话",resumed.answer().reply());
        assertEquals("reused",resumed.answer().steps().getFirst().status());
        assertEquals(failed.id(),resumed.resumedFrom());
        assertFalse(store.runs().stream().anyMatch(Run::resumable));
        run(request,400);
        run(Map.of("resumeFrom",resumed.id()),400);
        assertEquals(2,failures.get());
    }

    @Test void startupRecoversCheckpointWithoutReplayingCompletedNodes() throws Exception {
        var attempt = log.begin(uuid(),new RunsApi.Question("故障","triage",null,null,false));
        attempt.results().put("summary",new Outcome(new Answer("保存的结果","","local",List.of(),12),null,null,
            new Step("文本模板","保存的结果",10,"summary","success",1)));
        log.checkpoint(attempt);
        log.recoverInterrupted();
        log.recoverInterrupted();
        var interrupted = store.runs().getFirst();
        assertEquals("已停止",interrupted.error());
        assertTrue(interrupted.resumable());
        var resumed = run(Map.of("resumeFrom",interrupted.id()),200);
        assertTrue(resumed.answer().reply().startsWith("保存的结果\n优先处理"));
        assertEquals(0,resumed.answer().tokens());
        assertEquals(2,store.runs().size());
    }

    @Test void noEvidenceNeedsConsentThenCreatesOneGeneralTicket() throws Exception {
        var thread=UUID.randomUUID();
        var draft=ask("未知政策",thread,200);
        assertEquals("handoff",draft.answer().action().tool());
        String path="/api/tickets/"+draft.id()+"/confirm";
        mvc.perform(post(path).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("confirmed",true,"reason","问题")))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/desk/tickets").with(authentication(owner))).andExpect(jsonPath("$").isEmpty());
        String number=confirm(draft);
        var again=ask("转人工",thread,200);
        assertEquals(number,confirm(again));
        mvc.perform(get("/api/desk/tickets").with(authentication(owner))).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].state").value("WAITING")).andExpect(jsonPath("$[0].basis").value("未命中知识库"));
    }

    private String confirm(Run draft) throws Exception {
        var response=mvc.perform(post("/api/tickets/"+draft.id()+"/confirm").with(authentication(owner)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(
                Map.of("confirmed",true,"share",true,"reason","请帮我核实")))).andExpect(status().isOk())
            .andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).get("number").asText();
    }

    @Test void policyAndOrderReviewReachDeskAndReplyComesBack() throws Exception {
        var thread=UUID.randomUUID();
        var data=mvc.perform(post("/api/orders/examples").with(authentication(owner)).with(csrf()))
            .andReturn().getResponse();
        String order=json.readTree(data.getContentAsByteArray()).get(0).get("number").asText();
        var policy=ask("退货政策",thread,200).answer();
        assertNull(policy.action());
        assertEquals(3,policy.tokens());
        assertTrue(ask("我的订单能退吗",thread,200).answer().action().number().isBlank());
        var draft=ask(order,thread,200);
        assertEquals("退货条款",draft.answer().action().basis());
        assertTrue(draft.answer().reply().contains("无法判定"));
        String number=confirm(draft), path="/api/desk/tickets/"+number;
        assertEquals(number,confirm(ask("转人工",thread,200)));
        mvc.perform(post(path+"/claim").with(authentication(owner)).with(csrf())).andExpect(status().isOk());
        mvc.perform(post(path+"/claim").with(authentication(owner)).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(path+"/resolve").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("reply","请核对签收日期")))).andExpect(status().isOk());
        mvc.perform(get("/api/tickets").with(authentication(owner))).andExpect(jsonPath("$[0].state").value("RESOLVED"))
            .andExpect(jsonPath("$[0].reply").value("请核对签收日期"));
        asOwner();
        assertTrue(outbox.unread().isEmpty());
        var broken=new NotificationOutbox(db,metrics,id->{throw new java.io.IOException();});
        broken.dispatch();
        assertTrue(outbox.unread().isEmpty());
        String event=db.queryForObject("select event_id from ticket_notifications where ticket_no=? and attempts=1",
            String.class,number);
        db.update("update ticket_notifications set next_attempt=0 where event_id=?",event);
        outbox.dispatch();
        delivery.deliver(event);
        assertEquals(1,outbox.unread().size());
        mvc.perform(put("/api/notifications/read").with(authentication(owner)).with(csrf())).andExpect(status().isOk());
        delivery.deliver(event);
        mvc.perform(get("/api/notifications/tickets").with(authentication(owner))).andExpect(jsonPath("$").isEmpty());
    }

    @Test void metricsAreBoundedAndNeverExposeMessages() throws Exception {
        var run=run(Map.of("appId","sales","message","private-question"),422);
        assertTrue(metrics.timer("flowmind.run","status","FAILED").count()>0);
        assertTrue(metrics.counter("flowmind.tokens.reported").count()>=0);
        mvc.perform(get("/actuator/prometheus").with(authentication(owner))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/prometheus").with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").with(anonymous())
            .header("X-FlowMind-Metrics","test-only-metrics-secret-for-mockmvc"))
            .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("flowmind_run_seconds")));
        for(var m:metrics.getMeters()) {
            assertFalse(m.getId().toString().contains(run.message()));
            assertFalse(m.getId().toString().contains(run.id()));
        }
    }

    @Test void onlyExplicitShareExposesLegacyOrderTicket() throws Exception {
        var data=mvc.perform(post("/api/orders/examples").with(authentication(owner)).with(csrf()))
            .andReturn().getResponse();
        var number=json.readTree(data.getContentAsByteArray()).get(0).get("number").asText();
        var draft=ask("申请售后 "+number,UUID.randomUUID(),200);
        var ticket=mvc.perform(post("/api/tickets/"+draft.id()+"/confirm").with(authentication(owner)).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("confirmed",true,"reason","核实"))))
            .andExpect(jsonPath("$.state").value("LOCAL")).andReturn().getResponse();
        var path="/api/tickets/"+json.readTree(ticket.getContentAsByteArray()).get("number").asText()+"/share";
        mvc.perform(get("/api/desk/tickets").with(authentication(owner))).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post(path).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{}")).andExpect(status().isBadRequest());
        for(int i=0;i<2;i++)
            mvc.perform(post(path).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmed\":true}")).andExpect(jsonPath("$.state").value("WAITING"));
        mvc.perform(get("/api/desk/tickets").with(authentication(owner))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void publishedGraphSurvivesDraftChanges() throws Exception {
        var base = store.get("sales");
        String id = uuid();
        store.insert(Actor.current().org(),id,new App(id,"统计副本","工作流","",base.icon(),base.color(),false,
            base.nodes(),0,0,0),System.currentTimeMillis());
        mvc.perform(post("/api/apps/"+id+"/publish").with(authentication(owner)).with(csrf())).andExpect(status().isOk());
        var changed = new App(id,"新草稿","工作流","","Workflow","blue",false,
            List.of(new Node("task","format","草稿",List.of(),0,0)),1,0,0);
        mvc.perform(put("/api/apps/"+id).with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(changed))).andExpect(status().isOk());
        asOwner();
        assertEquals(base.nodes(),store.release(store.get(id)));
        assertEquals(changed.nodes(),store.get(id).nodes());
        var body = new RunsApi.Question("1, 2, 3",id,null,UUID.randomUUID(),true);
        mvc.perform(post("/api/runs").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(body))).andExpect(status().isOk())
            .andExpect(jsonPath("$.answer.reply").value(org.hamcrest.Matchers.containsString("总计 6")));
        mvc.perform(post("/api/runs").with(authentication(owner)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(body))).andExpect(status().isBadRequest());
    }
}
