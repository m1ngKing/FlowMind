package dev.flowmind;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
@RestController
public class FlowMind {
    private final RestClient ai;

    public FlowMind(@Value("${ai.base-url}") String url) {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .version(HttpClient.Version.HTTP_1_1).build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(30));
        ai = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    public static void main(String[] args) {
        SpringApplication.run(FlowMind.class, args);
    }

    public record Question(String message) {}
    public record Step(String name, String detail) {}
    public record Answer(String reply, String source, String mode, List<Step> steps) {}
    public record Run(UUID id, long elapsedMs, Answer answer) {}

    @PostMapping("/api/runs")
    public Run run(@RequestBody Question input) {
        if (input.message() == null || input.message().isBlank() || input.message().length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        long start = System.nanoTime();
        try {
            var result = ai.post().uri("/support").body(new Question(input.message().strip()))
                    .retrieve().body(Answer.class);
            if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
            return new Run(UUID.randomUUID(), (System.nanoTime() - start) / 1_000_000, result);
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI service unavailable", e);
        }
    }
}
