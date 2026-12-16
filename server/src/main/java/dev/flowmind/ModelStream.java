package dev.flowmind;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import static dev.flowmind.Domain.Answer;

/** Private Python protocol uses one UTF-8 JSON event per line. EOF alone is never success. */
final class ModelStream {
    record Event(String type, String text, Answer answer, String reason) {}

    static Answer read(RestClient ai, Object body, Workspace store, Consumer<String> deltas) {
        return ai.post().uri("/support/stream").body(body).exchange((request, response) -> {
            if (response.getStatusCode().value() == 409)
                throw new IllegalArgumentException("未配置模型，请启动模型服务并在 Python 端启用模型。");
            if (!response.getStatusCode().is2xxSuccessful())
                throw new RestClientException("AI request failed");
            try (var input = new BufferedReader(new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                var received = new StringBuilder();
                String line;
                while ((line = input.readLine()) != null) {
                    if (Thread.currentThread().isInterrupted()) throw new IllegalArgumentException("已停止");
                    var event = store.decode(line, Event.class);
                    switch (event.type()) {
                        case "delta" -> {
                            if (event.text() == null || received.length()+event.text().length()>8000)
                                throw new IllegalArgumentException("模型输出异常或过长");
                            received.append(event.text());
                            deltas.accept(event.text());
                        }
                        case "done" -> {
                            var answer = event.answer();
                            if (answer == null || answer.reply() == null ||
                                (!received.isEmpty() && !answer.reply().contentEquals(received)))
                                throw new IllegalArgumentException("模型返回的内容不完整，请重试。");
                            return answer;
                        }
                        case "failed" -> throw new IllegalArgumentException(
                            "timeout".equals(event.reason()) ? "模型响应超时，请重试。" :
                            "模型调用失败，请检查模型服务和配置后重试。");
                        default -> throw new IllegalArgumentException("无法识别模型事件");
                    }
                }
                throw new IllegalArgumentException("模型连接中断，请重试。");
            } catch (IllegalStateException e) {
                throw new RestClientException("Invalid stream", e);
            }
        });
    }
}
