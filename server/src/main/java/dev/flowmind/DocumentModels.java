package dev.flowmind;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;

@RestController
@RequestMapping("/api/knowledge")
class DocumentModels {
    private static final List<String> ALL = List.of("base","lora","nf4","qlora");
    private final RestClient client;
    private final String key;
    private final Knowledge knowledge;

    DocumentModels(Knowledge knowledge, @Value("${flowmind.sft.key:}") String key,
                   @Value("${flowmind.sft.url:http://127.0.0.1:18185}") String url) {
        this.knowledge = knowledge;
        this.key = key;
        client = Engine.client(url);
    }

    record Status(List<String> modes) {}
    record Raw(String mode, String output, long ms) {}
    record Prediction(String mode, String output, long ms, String status, Integer citation) {}
    record Result(List<Evidence> evidence, List<Prediction> predictions) {}

    @GetMapping("/models")
    Status status() {
        if (!key.isBlank()) {
            try {
                var response = client.get().uri("/ready").header("X-Model-Key",key).retrieve().body(Status.class);
                if (response!=null && ALL.equals(response.modes())) return response;
            } catch (RestClientException ignored) { }
        }
        return new Status(List.of());
    }

    static Prediction verify(Raw raw, List<Evidence> docs) {
        var output = raw.output().strip();
        if (output.matches("依据不足[。.!！?？]*"))
            return new Prediction(raw.mode(),output,raw.ms(),"refused",null);
        for (int i=0; i<docs.size(); i++) {
            for (String sentence : docs.get(i).body().split("(?<=[。！？])|\\R")) {
                if (sentence.strip().equals(output) && output.matches(".+[。！？]"))
                    return new Prediction(raw.mode(),output,raw.ms(),"quoted",i+1);
            }
        }
        return new Prediction(raw.mode(),output,raw.ms(),"unverified",null);
    }

    private Result infer(String text, List<Evidence> docs, String mode) {
        if (docs.isEmpty()) return new Result(docs,List.of());
        if (key.isBlank()) throw unavailable();
        try {
            var body = Map.of("question",text,"passages",docs.stream().map(Evidence::body).toList(),"mode",mode);
            var rows = client.post().uri("/infer").header("X-Model-Key",key).body(body)
                .retrieve().body(Raw[].class);
            var modes = mode.equals("compare") ? ALL : List.of(mode);
            if (rows==null || rows.length!=modes.size()) throw unavailable();
            var predictions = new ArrayList<Prediction>();
            for(int i=0; i<rows.length; i++) {
                var row = rows[i];
                if(row==null || !modes.get(i).equals(row.mode()) || row.output()==null ||
                    row.output().length()>2000 || row.ms()<0) throw unavailable();
                predictions.add(verify(row,docs));
            }
            return new Result(docs,predictions);
        } catch (HttpClientErrorException.TooManyRequests busy) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"本机模型正在推理，请稍后重试");
        } catch (RestClientException ex) {
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"微调模型未就绪，请启动本机推理服务或切换默认模型");
    }

    @PostMapping("/answers")
    Result compare(@RequestBody KnowledgeApi.Query input) {
        String text = required(input.text(),500,"问题");
        try {
            return infer(text,knowledge.search(text),"compare");
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"文档检索暂不可用，请检查向量服务");
        }
    }

    Answer answer(String mode, String text, List<Evidence> docs) {
        var result = infer(text,docs,mode);
        var p = result.predictions().isEmpty() ? null : result.predictions().getFirst();
        String name = mode.equals("lora") ? "LoRA" : "QLoRA";
        var step = new Step("千问 0.5B · "+name, p==null ? "未命中文档，跳过推理" :
            switch(p.status()) {
                case "quoted" -> "已核对文档原句";
                case "refused" -> "模型判断依据不足";
                default -> "输出未通过原句核对";
            },p==null ? 0 : p.ms());
        if(p==null || p.citation()==null)
            return new Answer("文档依据不足，请联系人工客服核实。","",mode,List.of(step),null,List.of());
        var e = docs.get(p.citation()-1);
        return new Answer(p.output(),e.filename()+" · 第 "+e.page()+" 页 · 片段 "+e.part(),
            mode,List.of(step),null,List.of(e));
    }
}
