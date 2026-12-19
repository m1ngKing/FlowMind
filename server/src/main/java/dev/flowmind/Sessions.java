package dev.flowmind;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
class Sessions {
    static final Duration LIFETIME = Duration.ofHours(8);
    private final StringRedisTemplate redis;

    record Closed(String id) {}
    private final org.springframework.context.ApplicationEventPublisher events;
    Sessions(StringRedisTemplate redis, org.springframework.context.ApplicationEventPublisher events) {
        this.redis = redis;
        this.events = events;
    }

    void open(String session, Actor user) {
        redis.opsForValue().set("flowmind:session:"+session, user.id(), LIFETIME);
    }

    boolean valid(String session, String id) {
        return id.equals(redis.opsForValue().get("flowmind:session:"+session));
    }

    void close(String session) {
        events.publishEvent(new Closed(session));
        redis.delete("flowmind:session:"+session);
    }

    void limit(String email) {
        var key = "flowmind:login:"+Accounts.digest(email);
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1) redis.expire(key,Duration.ofMinutes(10));
        if (n == null || n > 8)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"登录尝试过多，请稍后再试");
    }

    void clear(String email) { redis.delete("flowmind:login:"+Accounts.digest(email)); }
}
