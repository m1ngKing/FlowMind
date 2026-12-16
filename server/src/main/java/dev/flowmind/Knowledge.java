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

    List<Evidence> search(String query) {
        String text=required(query,500,"问题"), org=current().org();
        if(!Boolean.TRUE.equals(db.queryForObject(
                "select exists(select 1 from knowledge_files where org_id=?)",Boolean.class,org))) return List.of();
        String embedding=vector(ai.post().uri("/knowledge/embed").body(Map.of("text",text))
            .retrieve().body(float[].class));
        return db.query("""
            select f.filename,c.part,c.page_number,c.start_pos,c.end_pos,c.body,
                1 - (c.embedding <=> cast(? as vector)) as score
            from knowledge_chunks c join knowledge_files f on c.org_id=f.org_id and c.file_id=f.id
            where c.org_id=? order by score desc,f.id,c.part limit 3
            """,(r,i)->new Evidence(r.getString(1),r.getInt(2),r.getInt(3),r.getInt(4),r.getInt(5),
                r.getString(6),r.getDouble(7)),embedding,org).stream().filter(e->e.score()>=MIN_SCORE).toList();
    }
}
