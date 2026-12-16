package dev.flowmind;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class Domain {
    record Node(String id, String type, String config, List<String> after, double x, double y) {}
    record App(String id, String name, String kind, String summary, String icon, String color,
               boolean favorite, List<Node> nodes, int version, long created, long updated) {}
    record Doc(String id, String title, String keywords, String body) {}
    record Step(String name, String detail, long elapsedMs) {}
    record Evidence(String filename,int part,int page,int start,int end,String body,double score) {}
    record Action(String tool,String number,String product,String reason) {}
    record Answer(String reply, String source, String mode, List<Step> steps, Integer tokens, List<Evidence> evidence, Action action) {
        Answer(String reply,String source,String mode,List<Step> steps,Integer tokens,List<Evidence> evidence) {
            this(reply,source,mode,steps,tokens,evidence,null);
        }
        Answer(String reply,String source,String mode,List<Step> steps,Integer tokens) {
            this(reply,source,mode,steps,tokens,List.of());
        }
    }
    record Run(String id, String appId, String threadId, long started, long elapsedMs, String message,
               Answer answer, String error, int version) {}

    static String uuid() { return UUID.randomUUID().toString(); }

    static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    static String required(String value, int limit, String field) {
        if (value == null || value.isBlank() || value.length() > limit)
            throw bad(field + "不能为空且最多 " + limit + " 个字符");
        return value.strip();
    }
}
