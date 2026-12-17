package dev.flowmind;

import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;

@Service
class ServiceAgent {
    private final Orders orders;
    private static final Pattern NUMBER=Pattern.compile("(?i)FM[0-9a-f]{8}(?![a-z0-9])");
    private static final Pattern EXPLICIT=Pattern.compile("(?i)FM[0-9a-z]|[0-9]{4,}|订单号|另一|另外|其他订单|别的订单|换一");
    private static final Set<String> TOOLS=Set.of("get_order","track_shipment","prepare_ticket","handoff","review_order");
    record Plan(String tool,String method,Integer tokens,String guide,Long guide_ms) {}

    ServiceAgent(Orders orders) { this.orders=orders; }

    private static long elapsed(long start) { return (System.nanoTime()-start)/1_000_000; }

    private static Answer response(Plan plan,String reply,Action state) {
        return new Answer(reply,"","agent",List.of(),plan.tokens(),List.of(),state);
    }

    Answer unanswered(String text,Answer answer) {
        String reply="知识库没有匹配条款，无法据此判断。";
        boolean viewer=Actor.current().role()==Actor.Role.VIEWER;
        return new Answer(reply+(viewer?"请联系企业管理员核实。":"可以补充问题，或确认后提交给企业客服核实。"),
            "",answer.mode(),answer.steps(),answer.tokens(),answer.evidence(),
            viewer?null:new Action("handoff","","",text,"未命中知识库"));
    }

    // Python selects a capability. Identifiers come only from user text or this user's own thread.
    Answer answer(RestClient ai,String id,String text,List<Run> recent,List<Step> steps,
                  java.util.function.Supplier<Answer> knowledge) {
        Action prior=recent.isEmpty()?null:recent.getLast().answer().action();
        String previous=prior==null?"":prior.tool();
        String lastNumber=prior==null?"":prior.number();
        long start=System.nanoTime();
        var plan=ai.post().uri("/agent/plan").body(Map.of("run_id",id,"message",text,
            "previous",previous,"number",lastNumber)).retrieve().body(Plan.class);
        if(plan==null||plan.tool()==null) throw new RestClientException("Missing agent plan");
        String tool=plan.tool();
        long ms=plan.guide_ms()==null?0:plan.guide_ms();
        steps.add(new Step("Agent 选择工具",plan.method()+" · "+tool,Math.max(0,elapsed(start)-ms)));
        if(tool.equals("knowledge")) {
            var result=knowledge.get();
            Integer tokens=plan.tokens()==null || result.tokens()==null ? null : plan.tokens()+result.tokens();
            var combined=new Answer(result.reply(),result.source(),result.mode(),result.steps(),tokens,result.evidence());
            return "demo".equals(combined.mode()) && combined.source().isBlank()?unanswered(text,combined):combined;
        }
        if(tool.equals("dismiss")) return response(plan,"本轮未提交任何工单。已有工单的状态不会因此改变。",null);
        if(tool.equals("service_guide")) {
            if(plan.guide()==null || plan.guide().isBlank()) {
                steps.add(new Step("MCP · service_guide","工具不可用",ms));
                throw new IllegalArgumentException("售后指南暂不可用，请稍后再试。");
            }
            steps.add(new Step("MCP · service_guide",plan.guide(),ms));
            return response(plan,plan.guide(),null);
        }
        if(!TOOLS.contains(tool)) throw new IllegalArgumentException("无法确认工具类型，请换个问法。");
        var numbers=NUMBER.matcher(text).results().map(match->match.group().toUpperCase(Locale.ROOT))
            .distinct().limit(2).toList();
        String number=numbers.isEmpty()?(EXPLICIT.matcher(text).find()?"":lastNumber):numbers.getFirst();
        String basis=recent.reversed().stream().map(r -> r.answer().source())
            .filter(s -> s!=null && !s.isBlank()).findFirst().orElse("");
        String reason=prior!=null && prior.tool().equals(tool) && prior.number().isEmpty()
            && !numbers.isEmpty() ? prior.reason() : text;
        if (tool.equals("handoff")) {
            if (Actor.current().role()==Actor.Role.VIEWER)
                return response(plan,"当前角色只能查询，请联系企业管理员核实。",null);
            if (text.matches("(请|麻烦|帮我|请帮我|我要|我想)?(转人工|转接人工|人工客服|人工核实|人工服务|真人客服|找人工|人工)[。！!？?]*") && !recent.isEmpty()) {
                reason=prior!=null && !prior.reason().isBlank()?prior.reason():recent.getLast().message();
                if (prior!=null && prior.basis()!=null && !prior.basis().isBlank()) basis=prior.basis();
            }
            if (number.isEmpty() && !text.matches("(?is).*(FM[0-9a-z]|订单号).*")) {
                steps.add(new Step("人工转接","等待本人确认，无关联订单",0));
                return response(plan,"请核对需要人工处理的问题。确认后，企业客服可在工单中心接单。",
                    new Action("handoff","","",reason,basis));
            }
        }
        if (!Set.of("prepare_ticket","review_order","handoff").contains(tool)) reason="";
        if(number.isEmpty() || numbers.size()>1) {
            steps.add(new Step("补充参数","需要一个明确的订单号，尚未查询",0));
            return response(plan,"请提供一个 FM 开头的本人订单号。可在上方「示例订单」中选择并发送订单号。",
                new Action(tool.equals("handoff")?"get_order":tool,"","",reason));
        }
        start=System.nanoTime();
        try {
            var order=orders.find(number);
            steps.add(new Step("只读 · get_order",order.number()+" · "+order.product()+" · "+order.state(),elapsed(start)));
            Action action=new Action(tool,number,order.product(),reason);
            String label="示例订单 "+number+" · "+order.product();
            if(tool.equals("track_shipment")) {
                long clock=System.nanoTime();
                var shipment=orders.track(number);
                steps.add(new Step("只读 · track_shipment",shipment.tracking()+" · "+shipment.progress(),elapsed(clock)));
                return response(plan,label+"\n"+order.state()+" · "+shipment.progress()+"\n模拟运单号 "+shipment.tracking(),action);
            }
            if(Set.of("prepare_ticket","review_order","handoff").contains(tool)) {
                if(Actor.current().role()==Actor.Role.VIEWER) {
                    steps.add(new Step("工单权限","使用者仅可查询",0));
                    return response(plan,label+"\n当前角色只能查询，提交工单需要编辑者或管理权限。",null);
                }
                steps.add(new Step("准备工单","已核对订单归属，等待用户确认",0));
                String notice=tool.equals("review_order") ?
                    "仅凭订单状态无法判定退货资格，需核实签收日期、商品和配件情况。" :
                    "已准备申请草稿。";
                return response(plan,label+" · "+order.state()+"\n"+notice+"请核对说明，确认后交给企业客服处理。",
                    new Action(tool,number,order.product(),reason,basis));
            }
            return response(plan,label+"\n订单金额 ¥"+order.total().toPlainString()+" · "+order.state(),action);
        } catch(ResponseStatusException missing) {
            if(missing.getStatusCode()!=HttpStatus.NOT_FOUND) throw missing;
            steps.add(new Step("只读 · get_order","没有匹配的本人订单",elapsed(start)));
            return response(plan,"未查到可访问的订单，请核对本人订单号后重试。",
                new Action(tool.equals("handoff")?"get_order":tool,"","",reason));
        }
    }
}
