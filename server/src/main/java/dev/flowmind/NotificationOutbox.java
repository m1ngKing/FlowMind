package dev.flowmind;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.*;
import static dev.flowmind.Actor.current;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="flowmind.dispatch.enabled",matchIfMissing=true)
class NotificationScheduling {}

@Service
class NotificationOutbox {
    interface Publisher { void send(String id) throws Exception; }
    record Pending(String id,int attempts) {}
    record Notice(String number,long delivered) {}
    private final JdbcTemplate db;
    private final MeterRegistry metrics;
    private final Publisher publisher;

    NotificationOutbox(JdbcTemplate db,MeterRegistry metrics,Publisher publisher) {
        this.db=db;
        this.metrics=metrics;
        this.publisher=publisher;
    }

    List<Notice> unread() {
        return db.query("""
            select ticket_no,delivered from ticket_notifications
            where org_id=? and user_id=? and delivered is not null and seen=false
            order by delivered desc
            """,(r,i)->new Notice(r.getString(1),r.getLong(2)),current().org(),current().id());
    }

    @Scheduled(fixedDelayString="${flowmind.dispatch.delay:2000}")
    void dispatch() {
        var due=db.query("""
            select event_id,attempts from ticket_notifications
            where delivered is null and next_attempt<=? order by next_attempt limit 32
            """,(r,i)->new Pending(r.getString(1),r.getInt(2)),System.currentTimeMillis());
        for(var event:due) {
            long now=System.currentTimeMillis();
            // A lease survives a JVM exit between publish and confirm. Only delivery ends retries.
            if(db.update("""
                update ticket_notifications set attempts=attempts+1,next_attempt=?
                where event_id=? and delivered is null and next_attempt<=? and attempts=?
                """,now+60000,event.id(),now,event.attempts())!=1) continue;
            try {
                publisher.send(event.id());
                metrics.counter("flowmind.notifications.publish","result","accepted").increment();
            } catch(Exception failure) {
                long delay=Math.min(60000L,2000L << Math.min(5,event.attempts()));
                db.update("update ticket_notifications set next_attempt=? where event_id=? and delivered is null and attempts=?",
                    System.currentTimeMillis()+delay,event.id(),event.attempts()+1);
                metrics.counter("flowmind.notifications.publish","result","failed").increment();
                LoggerFactory.getLogger(NotificationOutbox.class).warn("Notification publish failed ({}), retry in {} ms",
                    failure.getClass().getSimpleName(),delay);
                if(failure instanceof InterruptedException) Thread.currentThread().interrupt();
                break;
            }
        }
    }
}

@Service
class NotificationDelivery {
    private final JdbcTemplate db;
    private final MeterRegistry metrics;

    NotificationDelivery(JdbcTemplate db,MeterRegistry metrics) {
        this.db=db;
        this.metrics=metrics;
    }

    // The conditional update commits before the listener returns and Spring acknowledges the message.
    void deliver(String id) {
        long now=System.currentTimeMillis();
        int count=db.update("update ticket_notifications set delivered=? where event_id=? and delivered is null",now,id);
        metrics.counter("flowmind.notifications.delivery","result",count==1?"delivered":"ignored").increment();
    }
}

@Service
@ConditionalOnProperty(name="flowmind.rabbit.enabled",havingValue="false",matchIfMissing=true)
class LocalPublisher implements NotificationOutbox.Publisher {
    private final NotificationDelivery delivery;
    LocalPublisher(NotificationDelivery delivery) { this.delivery=delivery; }
    public void send(String id) { delivery.deliver(id); }
}

@RestController
class NotificationsApi {
    private final NotificationOutbox outbox;

    NotificationsApi(NotificationOutbox outbox) { this.outbox=outbox; }

    @GetMapping("/api/notifications/tickets")
    List<NotificationOutbox.Notice> unread() { return outbox.unread(); }
}
