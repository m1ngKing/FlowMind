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
class WorkspaceTest {
    static HttpServer ai;
    static final ObjectMapper json = new ObjectMapper();
    @Autowired MockMvc mvc;
    @Autowired Workspace store;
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

    private void asOwner(){SecurityContextHolder.getContext().setAuthentication(owner);}

    @DynamicPropertySource
    static void stub(DynamicPropertyRegistry props) throws IOException {
        ai = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        ai.createContext("/agent/plan", exchange -> {
            try(exchange) {
                var input=json.readTree(exchange.getRequestBody());
                String text=input.path("message").asText();
                String tool=text.contains("物流")?"track_shipment":text.contains("售后")?"prepare_ticket":
                    text.startsWith("FM")?input.path("previous").asText():"knowledge";
                var bytes=json.writeValueAsBytes(Map.of("tool",tool,"method","test","tokens",0));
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
                if (input.path("message").asText().equals("故障")) {
                    exchange.sendResponseHeaders(503,-1);
                    return;
                }
                String result = input.path("previous").asText();
                if (result.isEmpty()) result = "新会话";
                var bytes = json.writeValueAsBytes(new Answer(result,"退货条款","demo",List.of(),0));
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
