package dev.flowmind;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
class RunMetrics {
    record Completed(String state,long duration,Integer tokens,List<Domain.Step> steps) {}
    private final MeterRegistry registry;
    RunMetrics(MeterRegistry registry) {
        this.registry=registry;
    }

    // Only committed attempts contribute. No user-supplied text or identifiers in labels.
    @TransactionalEventListener
    void record(Completed event) {
        registry.timer("flowmind.run","status",event.state()).record(event.duration(),TimeUnit.MILLISECONDS);
        if(event.tokens()==null) registry.counter("flowmind.tokens.unknown").increment();
        else registry.counter("flowmind.tokens.reported").increment(event.tokens());
        for(var step:event.steps()) {
            if(step.nodeId()!=null && ("success".equals(step.status()) || "failed".equals(step.status())))
                registry.timer("flowmind.node","status",step.status()).record(step.elapsedMs(),TimeUnit.MILLISECONDS);
        }
    }
}
