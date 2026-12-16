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
        "format","文本模板", "stats","数字统计", "classify","邮件分类", "generate","模型生成");
    private final RestClient ai;
    private final Workspace store;

    private final Knowledge knowledge;

    private final ServiceAgent agent;

    Engine(Workspace store, Knowledge knowledge, ServiceAgent agent, @Value("${ai.base-url}") String url) {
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
        for (var n : nodes) if (!ids.containsAll(n.after())) throw bad("连线指向不存在的节点");
    }

    // A root consumes the user input. Multiple parents are joined in connection order.
    static List<Node> order(List<Node> nodes) {
        check(nodes);
        var sorted = new ArrayList<Node>();
        var ready = new HashSet<String>();
        while (sorted.size()<nodes.size()) {
            var next = nodes.stream().filter(n -> !ready.contains(n.id()) && ready.containsAll(n.after()))
                .findFirst().orElseThrow(() -> bad("流程中存在循环连线，请断开后重试"));
            if (Set.of("generate","format","classify").contains(next.type()) && next.config().isBlank())
                throw bad("请填写「" + TYPES.get(next.type()) + "」的配置");
            sorted.add(next);
            ready.add(next.id());
        }
        return sorted;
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

    private Answer invoke(String id, Node node, String input, List<Run> recent, Consumer<String> deltas) {
        var config = node.config();
        if (node.type().equals("support") || node.type().equals("generate")) {
            if (input.length()>500) throw new IllegalArgumentException("问答或模型节点输入超过 500 字");
            boolean support = node.type().equals("support");
            String previous = recent.isEmpty() ? "" : recent.getLast().message()+"\n"+recent.getLast().answer().source();
            var history = recent.stream().map(run -> Map.of("question",run.message(),
                "reply",run.answer().reply().codePoints().limit(1000)
                    .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString())).toList();
            var matches = support ? knowledge.search(input) : List.<Evidence>of();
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
            case "format" -> config.replace("{{input}}", input);
            case "stats" -> stats(input);
            case "classify" -> Arrays.stream(config.strip().split("[,，、\\s]+"))
                .anyMatch(input::contains) ? "高优先级 · 建议优先处理" : "普通优先级 · 按常规顺序处理";
            default -> throw bad("未知节点");
        };
        return new Answer(output, "", "local", List.of(), 0);
    }

    Run execute(String id, String thread, App app, String message, boolean published, Consumer<String> deltas) {
        var nodes = order(published ? store.release(app) : app.nodes());
        long start = System.currentTimeMillis();
        var recent = store.recent(app.id(), thread);
        var parents = nodes.stream().flatMap(n -> n.after().stream()).collect(Collectors.toSet());
        var outputs = new LinkedHashMap<String,String>();
        var steps = new ArrayList<Step>();
        var evidence = new LinkedHashSet<Evidence>();
        Action action = null;
        var sources = new LinkedHashSet<String>();
        String mode = "local", error = null;
        Integer tokens = 0;
        for (var n : nodes) {
            String name = TYPES.get(n.type());
            long tick = System.nanoTime();
            try {
                if (Thread.currentThread().isInterrupted()) throw new IllegalArgumentException("已停止");
                String input = n.after().isEmpty() ? message :
                        n.after().stream().map(outputs::get).collect(Collectors.joining("\n"));
                if (input.length()>8000) throw new IllegalArgumentException("节点输入过长，请精简内容");
                // Only the single final output belongs in the chat. Keep intermediate nodes private.
                boolean terminal = !parents.contains(n.id()) && parents.size() == nodes.size()-1;
                boolean customerService = app.id().equals("support") && nodes.size()==1 && n.type().equals("support");
                var result = customerService ? agent.answer(ai,id,input,recent,steps) : null;
                if(result==null) result = invoke(id, n, input, recent, terminal ? deltas : null);
                else name="客服 Agent";
                action=result.action();
                if (Thread.currentThread().isInterrupted()) throw new IllegalArgumentException("已停止");
                if (result.tokens()==null) tokens = null;
                else if (tokens!=null) tokens += result.tokens();
                if (result.reply().length()>8000) throw new IllegalArgumentException("节点输出超过 8000 字");
                if (!"local".equals(result.mode())) mode = result.mode();
                if (!result.source().isBlank()) sources.add(result.source());
                outputs.put(n.id(), result.reply());
                if(result.evidence()!=null) evidence.addAll(result.evidence());
                steps.addAll(result.steps());
                steps.add(new Step(name, result.reply(), (System.nanoTime()-tick)/1_000_000));
            } catch (IllegalArgumentException e) {
                error = e.getMessage();
            } catch (HttpClientErrorException.Conflict e) {
                error = "未配置大模型。请在 Python 服务端启用模型，或使用知识库问答和本地节点。";
            } catch (RestClientException e) {
                error = "AI 服务不可用，请检查 Python 服务、模型配置或超时后重试。";
            }
            if (error!=null) {
                if (Thread.interrupted()) error = "已停止";
                if (n.type().equals("generate") || n.type().equals("support")) tokens = null;
                steps.add(new Step(name, error, (System.nanoTime()-tick)/1_000_000));
                break;
            }
        }
        String reply = error!=null ? "" : outputs.entrySet().stream()
            .filter(e -> !parents.contains(e.getKey())).map(Map.Entry::getValue).collect(Collectors.joining("\n"));
        var answer = new Answer(reply, String.join("、", sources), mode, steps, tokens,List.copyOf(evidence),error==null?action:null);
        return new Run(id, app.id(), thread, start, System.currentTimeMillis()-start, message, answer,
            error, published ? app.version() : 0);
    }
}
