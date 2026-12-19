package dev.flowmind;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import static dev.flowmind.Domain.*;

@Service
class Engine {
    private static final Map<String,String> TYPES = Map.of("support","知识库问答",
        "format","文本模板", "stats","数字统计", "classify","关键词优先级", "generate","模型生成",
        "condition","条件分支", "merge","结果汇合");
    private final RestClient ai;
    private final Workspace store;

    private final Knowledge knowledge;

    private final ServiceAgent agent;

    private final Scheduler scheduler;

    private final DocumentModels models;

    Engine(Scheduler scheduler, Workspace store, Knowledge knowledge, ServiceAgent agent, DocumentModels models, @Value("${ai.base-url}") String url) {
        this.models = models;
        this.scheduler = scheduler;
        this.agent = agent;
        this.store = store;
        this.knowledge = knowledge;
        this.ai = client(url);
    }

    static RestClient client(String url) {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .version(HttpClient.Version.HTTP_1_1).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(110));
        return RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    static void check(List<Node> nodes) {
        if (nodes == null || nodes.isEmpty() || nodes.size()>12) throw bad("请保留 1 至 12 个节点");
        var ids = new HashSet<String>();
        for (var n : nodes) {
            if (n == null || n.id()==null || !n.id().matches("[a-zA-Z0-9-]{1,64}") || !ids.add(n.id())
                || n.type()==null || !TYPES.containsKey(n.type()) || n.config()==null || n.config().length()>1500
                || n.after()==null || n.after().size()>12 || new HashSet<>(n.after()).size()!=n.after().size()
                || !Double.isFinite(n.x()) || !Double.isFinite(n.y())) throw bad("请检查节点类型、参数和连线");
        }
        for (var n : nodes) {
            if (!ids.containsAll(n.after())) throw bad("连线指向不存在的节点");
            if (!n.after().containsAll(n.branches().keySet()) || n.branches().values().stream().anyMatch(Objects::isNull))
                throw bad("分支标记必须对应有效上游");
        }
    }

    // A root consumes the user input. Multiple parents are joined in connection order.
    static List<Node> order(List<Node> nodes) {
        check(nodes);
        var sorted = new ArrayList<Node>();
        var ready = new HashSet<String>();
        while (sorted.size()<nodes.size()) {
            var next = nodes.stream().filter(n -> !ready.contains(n.id()) && ready.containsAll(n.after()))
                .findFirst().orElseThrow(() -> bad("流程中存在循环连线，请断开后重试"));
            if (Set.of("generate","format","classify","condition").contains(next.type()) && next.config().isBlank())
                throw bad("请填写「" + TYPES.get(next.type()) + "」的配置");
            if (next.type().equals("condition")) {
                if (keywords(next.config()).isEmpty()) throw bad("请填写分支关键词");
                var labels = nodes.stream().map(n -> n.branches().get(next.id()))
                    .filter(Objects::nonNull).collect(Collectors.toSet());
                if (labels.size()!=2) throw bad("条件分支必须连接「命中」和「未命中」两条路径");
            }
            for (var parent : sorted) {
                if (next.after().contains(parent.id()) && parent.type().equals("condition") != next.branches().containsKey(parent.id()))
                    throw bad("请为每条条件连线选择命中或未命中，仅条件节点支持分支标记");
            }
            if (next.type().equals("merge") && next.after().size()<2) throw bad("结果汇合至少需要两个上游节点");
            sorted.add(next);
            ready.add(next.id());
        }
        return sorted;
    }

    static List<String> keywords(String config) {
        return Arrays.stream(config.strip().split("[,，、\\s]+")).filter(s->!s.isBlank()).toList();
    }

    private static String stats(String value) {
        try {
            var list = Arrays.stream(value.strip().split("[,，;；\\s]+")).map(BigDecimal::new).toList();
            if (list.stream().anyMatch(n -> Math.abs((long)n.scale())>10 || n.precision()>20))
                throw new NumberFormatException();
            var sum = list.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            return "共 " + list.size() + " 项，总计 " + sum.toPlainString()
                + "，平均 " + sum.divide(BigDecimal.valueOf(list.size()), 2, RoundingMode.HALF_UP)
                + "，最低 " + Collections.min(list) + "，最高 " + Collections.max(list);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("统计节点需要数字，请用逗号或空格分隔，例如 120, 350, 80");
        }
    }

    record ModelInfo(String location, String name) {}

    ModelInfo modelInfo() {
        try {
            return ai.get().uri("/model").retrieve().body(ModelInfo.class);
        } catch (RestClientException unavailable) {
            return new ModelInfo("offline", "");
        }
    }

    void cancel(UUID id) {
        try {
            ai.delete().uri("/support/{id}",id).retrieve().toBodilessEntity();
        } catch (RestClientException ignored) {
            // Local cancellation still works when the AI service has gone offline.
        }
    }

    private Answer invoke(String id, Node node, String input, List<Run> recent, Consumer<String> deltas, String documentModel) {
        var config = node.config();
        if (node.type().equals("support") || node.type().equals("generate")) {
            if (input.length()>500) throw new IllegalArgumentException("问答或模型节点输入超过 500 字");
            boolean support = node.type().equals("support");
            String previous = recent.isEmpty() ? "" : recent.getLast().message()+"\n"+recent.getLast().answer().source();
            var history = recent.stream().map(run -> Map.of("question",run.message(),
                "reply",run.answer().reply().codePoints().limit(1000)
                    .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString())).toList();
            var matches = support ? knowledge.search(input) : List.<Evidence>of();
            if (support && documentModel!=null) return models.answer(documentModel,input,matches);
            var passages = matches.stream().map(e -> Map.of("label",e.filename()+" · 第 "+e.page()+" 页 · 片段 "+e.part(),
                "body",e.body())).toList();
            var data = Map.of("run_id", id, "message", input, "previous", previous, "history", support ? List.of() : history,
                "passages", passages, "docs", support ? store.docs() : List.of(), "instruction", support ? "" : config);
            var answer = deltas == null ? ai.post().uri("/support").body(data).retrieve().body(Answer.class)
                : ModelStream.read(ai, data, store, deltas);
            if (answer==null || answer.reply()==null || answer.reply().isBlank() || answer.steps()==null)
                throw new RestClientException("Invalid AI response");
            return new Answer(answer.reply(), answer.source(), answer.mode(), answer.steps(), answer.tokens(),matches);
        }
        var output = switch(node.type()) {
            case "condition", "merge" -> input;
            case "format" -> config.replace("{{input}}", input);
            case "stats" -> stats(input);
            case "classify" -> Arrays.stream(config.strip().split("[,，、\\s]+"))
                .anyMatch(input::contains) ? "高优先级 · 建议优先处理" : "普通优先级 · 按常规顺序处理";
            default -> throw bad("未知节点");
        };
        return new Answer(output, "", "local", List.of(), 0);
    }

    static String label(Node node) {
        return TYPES.get(node.type());
    }

    private Outcome evaluate(Scheduler.Work work, boolean customerService, List<Run> history,
                             Consumer<String> deltas, WorkflowTask task, String documentModel) {
        Node n = work.node();
        String input = work.input(), name = label(n);
        long start = System.nanoTime();
        UUID call = null;
        var extra = new ArrayList<Step>();
        String error;
        try {
            if (task.stopped()) throw new IllegalArgumentException("已停止");
            if (input.length()>8000) throw new IllegalArgumentException("节点输入过长，请精简内容");
            boolean model = Set.of("support","generate").contains(n.type());
            if (model) call = task.registerCall();
            String id = Objects.toString(call,"");
            java.util.function.Supplier<Answer> invokeNode=()->invoke(id,n,input,history,work.stream()?deltas:null,documentModel);
            var answer=customerService ? agent.answer(ai,id,input,history,extra,invokeNode) : invokeNode.get();
            if ("agent".equals(answer.mode())) name = "客服 Agent";
            if (task.stopped()) throw new IllegalArgumentException("已停止");
            if (answer.reply().length()>8000) throw new IllegalArgumentException("节点输出超过 8000 字");
            Boolean matched = n.type().equals("condition") ?
                keywords(n.config()).stream().anyMatch(input::contains) : null;
            String detail = matched==null ? answer.reply() : (matched?"命中":"未命中")+" · "+n.config();
            extra.addAll(answer.steps());
            var result = new Answer(answer.reply(),answer.source(),answer.mode(),extra,answer.tokens(),
                answer.evidence(),answer.action());
            return new Outcome(result,matched,null,new Step(name,detail,(System.nanoTime()-start)/1_000_000,
                n.id(),"success",work.wave()));
        } catch (IllegalArgumentException e) {
            error = Objects.requireNonNullElse(e.getMessage(),"节点输入无效");
        } catch (HttpClientErrorException.Conflict e) {
            error = "未配置大模型。请在 Python 服务端启用模型，或使用知识库问答和本地节点。";
        } catch (RestClientException e) {
            error = "AI 服务不可用，请检查 Python 服务、模型配置或超时后重试。";
        } catch (org.springframework.web.server.ResponseStatusException e) {
            error = Objects.requireNonNullElse(e.getReason(),"节点调用失败");
        } finally {
            if (call!=null) task.unregister(call);
        }
        if (task.stopped()) error = "已停止";
        var partial = new Answer("","","local",extra,call==null?0:null);
        return new Outcome(partial,null,error,new Step(name,error,(System.nanoTime()-start)/1_000_000,n.id(),
            task.stopped()?"stopped":"failed",work.wave()));
    }

    void execute(WorkflowLog.Attempt attempt, List<Run> history, Consumer<String> deltas,
                 WorkflowTask task, Runnable checkpoint) {
        var plan = attempt.plan();
        boolean agentEnabled = plan.appId().equals("support") && plan.nodes().size()==1 &&
            plan.nodes().getFirst().type().equals("support");
        scheduler.run(plan,attempt.results(),work -> evaluate(work,agentEnabled,history,deltas,task,plan.documentModel()),checkpoint,task);
    }

    // Reduce in graph order, never in the nondeterministic completion order of worker threads.
    static Run summarize(WorkflowLog.Attempt attempt, String error, long elapsed) {
        var plan = attempt.plan();
        var parents = Scheduler.parents(plan);
        var outputs = new ArrayList<String>();
        var steps = new ArrayList<Step>();
        var evidence = new LinkedHashSet<Evidence>();
        var sources = new LinkedHashSet<String>();
        Action action = null;
        String mode = "local";
        Integer tokens = 0;
        for (var node : order(plan.nodes())) {
            var result = attempt.results().get(node.id());
            if (result==null) continue;
            if (error==null) error = result.error();
            var answer = result.output();
            var step = result.step();
            if (answer!=null) {
                boolean cached = "reused".equals(step.status());
                if (!cached) {
                    if (answer.tokens()==null) tokens = null;
                    else if (tokens!=null) tokens += answer.tokens();
                    steps.addAll(answer.steps());
                }
                if (!"local".equals(answer.mode())) mode = answer.mode();
                if (answer.source()!=null && !answer.source().isBlank()) sources.add(answer.source());
                if (answer.evidence()!=null) evidence.addAll(answer.evidence());
                if (!parents.contains(node.id())) outputs.add(answer.reply());
                if (answer.action()!=null) action = answer.action();
            }
            steps.add(step);
        }
        if ("已停止".equals(error)) {
            steps.add(new Step("流程中断","保留已完成的节点，可从断点继续",0,null,"stopped",null));
        }
        var reply = error==null ? String.join("\n",outputs) : "";
        var answer = new Answer(reply,String.join("、",sources),mode,steps,tokens,List.copyOf(evidence),error==null?action:null);
        return new Run(attempt.id(),plan.appId(),plan.threadId(),attempt.started(),elapsed,plan.message(),
            answer,error,plan.version(),attempt.parent(),error!=null);
    }
}
