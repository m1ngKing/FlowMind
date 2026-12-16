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
    private static final Set<String> TOOLS=Set.of("get_order","track_shipment","prepare_ticket");
    record Plan(String tool,String method,Integer tokens,String guide,Long guide_ms) {}

    ServiceAgent(Orders orders) { this.orders=orders; }

    private static long elapsed(long start) { return (System.nanoTime()-start)/1_000_000; }

    private static Answer response(Plan plan,String reply,Action state) {
        return new Answer(reply,"","agent",List.of(),plan.tokens(),List.of(),state);
    }

    // Python selects a capability. Identifiers come only from user text or this user's own thread.
    Answer answer(RestClient ai,String id,String text,List<Run> recent,List<Step> steps) {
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
        if(tool.equals("knowledge")) return null;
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
        String reason=tool.equals("prepare_ticket")?
            (prior!=null && prior.tool().equals(tool) && prior.number().isEmpty()?prior.reason():text):"";
        if(number.isEmpty() || numbers.size()>1) {
            steps.add(new Step("补充参数","需要一个明确的订单号，尚未查询",0));
            return response(plan,"请提供一个 FM 开头的本人订单号。可在上方「示例订单」中选择并发送订单号。",
                new Action(tool,"","",reason));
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
            if(tool.equals("prepare_ticket")) {
                if(Actor.current().role()==Actor.Role.VIEWER) {
                    steps.add(new Step("工单权限","使用者仅可查询",0));
                    return response(plan,label+"\n当前角色只能查询，提交工单需要编辑者或管理权限。",null);
                }
                steps.add(new Step("准备工单","已核对订单归属，等待用户确认",0));
                return response(plan,label+"\n已准备售后申请草稿。请在当前会话核对工单状态。",action);
            }
            return response(plan,label+"\n订单金额 ¥"+order.total().toPlainString()+" · "+order.state(),action);
        } catch(ResponseStatusException missing) {
            if(missing.getStatusCode()!=HttpStatus.NOT_FOUND) throw missing;
            steps.add(new Step("只读 · get_order","没有匹配的本人订单",elapsed(start)));
            return response(plan,"未查到可访问的订单，请核对本人订单号后重试。",
                new Action(tool,"","",reason));
        }
    }
}
