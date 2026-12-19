package dev.flowmind;

import java.io.IOException;
import java.util.*;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Actor.current;
import static dev.flowmind.Domain.*;

@Service
class Knowledge {
    record FileInfo(String id,String filename,long created,int chunks) {}
    record Chunk(int page,int start,int end,String body,float[] vector) {}
    record Part(int part,int page,int start,int end,String body) {}
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final RestClient ai;
    static final double MIN_SCORE = 0.60;
    @Value("${flowmind.rag.recover:false}")
    private boolean recover;

    Knowledge(JdbcTemplate db, TransactionTemplate tx,@Value("${ai.base-url}") String url) {
        this.db=db;
        this.tx=tx;
        this.ai=Engine.client(url);
    }

    List<FileInfo> files() {
        return db.query("""
            select f.id,f.filename,f.created,count(*) from knowledge_files f
            join knowledge_chunks c on f.org_id=c.org_id and f.id=c.file_id
            where f.org_id=? group by f.id,f.filename,f.created order by f.created desc
            """,(r,i)->new FileInfo(r.getString(1),r.getString(2),r.getLong(3),r.getInt(4)),current().org());
    }

    List<Part> parts(String id) {
        return db.query("""
            select part,page_number,start_pos,end_pos,body from knowledge_chunks
            where org_id=? and file_id=? order by part
            """,(r,i)->new Part(r.getInt(1),r.getInt(2),r.getInt(3),r.getInt(4),r.getString(5)),current().org(),id);
    }

    void remove(String id) {
        if (db.update("delete from knowledge_files where org_id=? and id=?",current().org(),id)==0)
            throw bad("文档不存在，请刷新列表");
    }

    private static String vector(float[] values) {
        if (values==null || values.length!=512) throw new RestClientException("Unexpected embedding");
        double norm=0;
        for(float v:values) norm+=v*v;
        if (!Double.isFinite(norm) || Math.abs(norm-1)>0.01) throw new RestClientException("Invalid embedding");
        return Arrays.toString(values);
    }

    FileInfo upload(MultipartFile file) throws IOException {
        var name=required(file.getOriginalFilename(),180,"文件名");
        int dot=name.lastIndexOf('.');
        String kind=name.substring(dot+1).toLowerCase(Locale.ROOT);
        if (dot<1 || !Set.of("txt","md","pdf").contains(kind) || name.contains("/") || name.contains("\\")
                || name.codePoints().anyMatch(Character::isISOControl))
            throw bad("请选择 TXT、Markdown 或文字版 PDF 文件");
        if(file.isEmpty() || file.getSize()>2097152) throw bad("请上传非空且不超过 2 MB 的文件");
        String data=Base64.getEncoder().encodeToString(file.getBytes());
        String org=current().org(), id=uuid(), digest=Accounts.digest(data);
        long now=System.currentTimeMillis();
        try {
            var rows=ai.post().uri("/knowledge/parse").body(Map.of("kind",kind,"data",data))
                .retrieve().body(Chunk[].class);
            if(rows==null || rows.length==0 || rows.length>240) throw bad("未能生成有效片段");
            tx.executeWithoutResult(status->{
                db.update("insert into knowledge_files values(?,?,?,?,?)",org,id,name,digest,now);
                db.batchUpdate("insert into knowledge_chunks values(?,?,?,?,?,?,?,cast(? as vector))",
                    IntStream.range(0,rows.length).mapToObj(i->{
                        var c=rows[i];
                        return new Object[]{org,id,i+1,c.page(),c.start(),c.end(),c.body(),vector(c.vector())};
                    }).toList());
            });
            return new FileInfo(id,name,now,rows.length);
        } catch(DuplicateKeyException duplicate) {
            throw bad("文件名或内容已存在，请先核对文档列表");
        } catch(HttpClientErrorException invalid) {
            throw bad("无法解析，请检查 UTF-8 编码、PDF 文字层和文档长度，暂不支持加密文档");
        } catch(RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"向量服务不可用，请检查本机模型和 Python 服务");
        }
    }

    record Ranked(Map<String,List<Integer>> rankings,List<Double> lexical,List<Double> fusion,List<Double> logits) {}
    record Hit(Evidence evidence,double score) {}
    record Comparison(int size,Map<String,List<Hit>> rankings) {}

    static Comparison resolve(List<Evidence> rows,Ranked data) {
        int size=rows.size();
        if(data==null || data.rankings()==null || data.lexical()==null || data.fusion()==null || data.logits()==null ||
            data.lexical().size()!=size || data.fusion().size()!=size || data.logits().size()!=size ||
            !data.rankings().keySet().containsAll(List.of("baseline","dense","bm25","rrf")))
            throw new RestClientException("Missing ranking data");
        var result=new LinkedHashMap<String,List<Hit>>();
        data.rankings().forEach((method,ids)->{
            if(ids==null || ids.size()>3 || new HashSet<>(ids).size()!=ids.size())
                throw new RestClientException("Invalid ranking");
            var hits=new ArrayList<Hit>();
            for(Integer id:ids) {
                if(id==null || id<0 || id>=size) throw new RestClientException("Unknown passage");
                Double score=switch(method) {
                    case "baseline","dense" -> Double.valueOf(rows.get(id).score());
                    case "bm25" -> data.lexical().get(id);
                    case "rrf" -> data.fusion().get(id);
                    case "rerank","filtered" -> data.logits().get(id);
                    case "cascade" -> data.rankings().get("baseline").isEmpty()
                        ? data.logits().get(id) : Double.valueOf(rows.get(id).score());
                    default -> throw new RestClientException("Unknown method");
                };
                if(score==null || !Double.isFinite(score)) throw new RestClientException("Invalid score");
                hits.add(new Hit(rows.get(id),score));
            }
            result.put(method,hits);
        });
        return new Comparison(size,result);
    }

    Comparison compare(String query) {
        String text=required(query,500,"问题");
        var rows=candidates(embedding(text),501);
        if(rows.isEmpty()) throw bad("请先上传知识库文档");
        if(rows.size()>500) throw bad("对比实验最多支持 500 个片段，请使用普通检索");
        return rank(text,rows);
    }

    private Comparison rank(String text,List<Evidence> rows) {
        var data=ai.post().uri("/knowledge/rank").body(Map.of("text",text,
            "documents",rows.stream().map(Evidence::body).toList(),
            "cosine",rows.stream().map(Evidence::score).toList())).retrieve().body(Ranked.class);
        return resolve(rows,data);
    }

    List<Evidence> search(String query) {
        String text=required(query,500,"问题");
        if(!Boolean.TRUE.equals(db.queryForObject(
                "select exists(select 1 from knowledge_files where org_id=?)",Boolean.class,current().org()))) return List.of();
        var embedding=embedding(text);
        var baseline=candidates(embedding,3).stream().filter(e->e.score()>=MIN_SCORE).toList();
        if(!recover || !baseline.isEmpty()) return baseline;
        var rows=candidates(embedding,501);
        if(rows.isEmpty() || rows.size()>500) return baseline;
        try {
            return rank(text,rows).rankings().getOrDefault("filtered",List.of()).stream()
                .filter(hit->hit.score()>=0).map(Hit::evidence).toList();
        } catch(RestClientException unavailable) {
            org.slf4j.LoggerFactory.getLogger(Knowledge.class).warn("Reranking unavailable; keeping dense results");
            return baseline;
        }
    }

    private String embedding(String text) {
        return vector(ai.post().uri("/knowledge/embed").body(Map.of("text",text))
            .retrieve().body(float[].class));
    }

    private List<Evidence> candidates(String embedding,int limit) {
        return db.query("""
            select f.filename,c.part,c.page_number,c.start_pos,c.end_pos,c.body,
                1 - (c.embedding <=> cast(? as vector)) as score
            from knowledge_chunks c join knowledge_files f on c.org_id=f.org_id and c.file_id=f.id
            where c.org_id=? order by score desc,f.filename,c.part limit ?
            """,(r,i)->new Evidence(r.getString(1),r.getInt(2),r.getInt(3),r.getInt(4),r.getInt(5),
                r.getString(6),r.getDouble(7)),embedding,current().org(),limit);
    }
}
