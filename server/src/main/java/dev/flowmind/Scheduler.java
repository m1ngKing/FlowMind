package dev.flowmind;

import jakarta.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.stream.Collectors;
import org.springframework.security.concurrent.DelegatingSecurityContextCallable;
import org.springframework.stereotype.Component;
import static dev.flowmind.Domain.*;

@Component
final class Scheduler {
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(48),Thread.ofPlatform().name("flow-node-",1).factory());

    @PreDestroy void shutdown() { workers.shutdownNow(); }

    record Work(Node node, String input, int wave, boolean stream) {}

    private static boolean active(Node node, String parent, Map<String,Outcome> results) {
        var result = results.get(parent);
        return result.output()!=null && Objects.equals(node.branches().get(parent),result.matched());
    }

    static Set<String> parents(Plan plan) {
        return plan.nodes().stream().flatMap(n -> n.after().stream()).collect(Collectors.toSet());
    }

    // The coordinator alone mutates results and writes checkpoints. Workers only see immutable inputs.
    void run(Plan plan, Map<String,Outcome> results, Function<Work,Outcome> invoke,
             Runnable checkpoint, WorkflowTask task) {
        var parents = parents(plan);
        var remaining = new ArrayList<>(plan.nodes());
        remaining.removeIf(n -> results.containsKey(n.id()));
        int wave = 0;
        while (!remaining.isEmpty() && !task.stopped()) {
            wave++;
            var ready = remaining.stream().filter(n -> results.keySet().containsAll(n.after())).toList();
            if (ready.isEmpty()) throw new IllegalStateException("无法解析节点依赖");
            remaining.removeAll(ready);
            var jobs = new ArrayList<Work>();
            for (var n : ready) {
                var inputs = n.after().stream().filter(id -> active(n,id,results))
                    .map(id -> results.get(id).output().reply()).toList();
                if (!n.after().isEmpty() && inputs.isEmpty()) {
                    results.put(n.id(),new Outcome(null,null,null,
                        new Step(Engine.label(n),"当前条件未选择此路径",0,n.id(),"skipped",wave)));
                    checkpoint.run();
                } else {
                    String input = inputs.isEmpty() ? plan.message() : String.join("\n",inputs);
                    boolean stream = !parents.contains(n.id()) && parents.size()==plan.nodes().size()-1;
                    jobs.add(new Work(n,input,wave,stream));
                }
            }
            if (jobs.size()==1) {
                var work = jobs.getFirst();
                if (task.stopped()) return;
                results.put(work.node().id(),invoke.apply(work));
                checkpoint.run();
            } else if (!jobs.isEmpty()) {
                parallel(jobs,invoke,results,checkpoint,task);
            }
            if (results.values().stream().anyMatch(r -> r.error()!=null)) return;
        }
    }

    private void parallel(List<Work> jobs, Function<Work,Outcome> invoke, Map<String,Outcome> results,
                          Runnable checkpoint, WorkflowTask task) {
        var queue = new ExecutorCompletionService<Outcome>(workers);
        var pending = new ArrayList<Future<Outcome>>();
        try {
            for (var job : jobs) {
                if (task.stopped()) return;
                try {
                    pending.add(queue.submit(new DelegatingSecurityContextCallable<>(() -> invoke.apply(job))));
                } catch (RejectedExecutionException busy) {
                    var node = job.node();
                    String error = "执行队列已满，请稍后从断点重试";
                    results.put(node.id(),new Outcome(null,null,error,
                        new Step(Engine.label(node),error,0,node.id(),"failed",job.wave())));
                }
            }
            for (int i=0; i<pending.size() && !task.stopped(); i++) {
                var result = queue.take().get();
                results.put(result.step().nodeId(),result);
                checkpoint.run();
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new IllegalStateException("节点执行异常",e.getCause());
        } finally {
            pending.forEach(future -> future.cancel(true));
        }
    }
}
