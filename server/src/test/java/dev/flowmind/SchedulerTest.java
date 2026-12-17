package dev.flowmind;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static dev.flowmind.Domain.*;

class SchedulerTest {
    @Test void concurrentRootsInheritIdentityAndJoinInEdgeOrder() {
        var actor = new Actor(uuid(),uuid(),"","","",Actor.Role.OWNER,0);
        SecurityContextHolder.getContext().setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of()));
        var scheduler = new Scheduler();
        try {
            var plan = new Plan("app",uuid(),"input",0,List.of(
                new Node("a","format","a",List.of(),0,0),
                new Node("b","format","b",List.of(),0,0),
                new Node("out","merge","",List.of("b","a"),0,0)),List.of());
            var results = new LinkedHashMap<String,Outcome>();
            var barrier = new CyclicBarrier(2);
            scheduler.run(plan,results,work -> {
                assertEquals(actor,Actor.current());
                var id = work.node().id();
                if (!id.equals("out")) {
                    try { barrier.await(3,TimeUnit.SECONDS); }
                    catch (Exception e) { throw new AssertionError("两个分支没有并行执行",e); }
                }
                String result = id.equals("out") ? work.input() : id;
                return new Outcome(new Answer(result,"","local",List.of(),0),null,null,
                    new Step("节点",result,0,id,"success",work.wave()));
            },()->{},new WorkflowTask());
            assertEquals("b\na",results.get("out").output().reply());
            assertEquals(2,results.get("out").step().wave());
        } finally {
            scheduler.shutdown();
            SecurityContextHolder.clearContext();
        }
    }

    @Test void conditionNeedsTwoPathsAndOnlyConditionCanLabelEdges() {
        var branch = new Node("c","condition","紧急",List.of(),0,0);
        var yes = new Node("y","format","yes",List.of("c"),0,0,Map.of("c",true));
        var no = new Node("n","stats","",List.of("c"),0,0,Map.of("c",false));
        var plain = new Node("c","format","text",List.of(),0,0);
        assertEquals(3,Engine.order(List.of(branch,yes,no)).size());
        for (var nodes : List.of(List.of(branch,yes),List.of(plain,yes,no),
                List.of(plain,new Node("single","merge","",List.of("c"),0,0)))) {
            assertThrows(org.springframework.web.server.ResponseStatusException.class,()->Engine.order(nodes));
        }
    }
}
