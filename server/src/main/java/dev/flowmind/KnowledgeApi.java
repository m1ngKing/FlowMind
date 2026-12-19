package dev.flowmind;

import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/knowledge")
class KnowledgeApi {
    private final Knowledge knowledge;
    KnowledgeApi(Knowledge knowledge) { this.knowledge=knowledge; }

    @GetMapping("/files")
    List<Knowledge.FileInfo> files() { return knowledge.files(); }

    @PostMapping("/files")
    Knowledge.FileInfo upload(@RequestParam MultipartFile file) throws IOException {
        return knowledge.upload(file);
    }

    @DeleteMapping("/files/{id}")
    void remove(@PathVariable String id) { knowledge.remove(id); }

    @GetMapping("/files/{id}")
    List<Knowledge.Part> parts(@PathVariable String id) { return knowledge.parts(id); }

    record Query(String text) {}
    @PostMapping("/compare")
    Knowledge.Comparison compare(@RequestBody Query query) {
        try { return knowledge.compare(query.text()); }
        catch(RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"对比失败，请检查向量服务和精排模型");
        }
    }

    @PostMapping("/search")
    List<Domain.Evidence> search(@RequestBody Query query) {
        try { return knowledge.search(query.text()); }
        catch(RestClientException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"检索服务不可用，请检查本机向量模型");
        }
    }
}
