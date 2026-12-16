package dev.flowmind;

import java.nio.file.*;
import java.sql.*;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import static dev.flowmind.Domain.uuid;

/** Optional one-time import. The old database is never modified or assigned to the first signup. */
@Component
class LegacyImport implements ApplicationRunner {
    private final JdbcTemplate db;
    private final String legacy;

    LegacyImport(JdbcTemplate db,@Value("${flowmind.legacy:}") String legacy) {
        this.db=db;
        this.legacy=legacy;
    }

    @Override
    @Transactional(rollbackFor=Exception.class)
    public void run(ApplicationArguments args) throws Exception {
        if(legacy.isBlank() || db.queryForObject("select count(*) from organizations where id='legacy'",Integer.class)>0)
            return;
        Path source=Path.of(legacy).toAbsolutePath().normalize();
        Path folder=source.getParent().resolve("private");
        if(!Files.isDirectory(folder))throw new IllegalStateException("Prepare the private data directory first");
        try(var old=DriverManager.getConnection("jdbc:h2:file:"+source+";ACCESS_MODE_DATA=r;IFEXISTS=TRUE","","");
            var stmt=old.createStatement()){
            db.update("insert into organizations values('legacy','我的工作空间')");
            try(var r=stmt.executeQuery("select * from profile where id=1")){
                if(!r.next())throw new SQLException("Missing legacy profile");
                db.update("""
                    insert into accounts(id,org_id,display_name,read_until,member_role,enabled)
                    values('legacy-owner','legacy',?,?,'OWNER',false)
                    """,r.getString("display_name"),r.getLong("read_until"));
            }
            // The order of these columns is shared with the v1 Flyway migration.
            for(String table: List.of("apps","docs","releases","runs")){
                String columns=switch(table){
                    case "apps" -> "id,title,kind,summary,icon,color,graph,version,created,updated";
                    case "docs" -> "id,title,keywords,body";
                    case "releases" -> "app_id,version,graph";
                    default -> "id,app_id,thread_id,started,elapsed,message,result,failure,version";
                };
                try(var r=stmt.executeQuery("select "+columns+" from "+table)){
                    int count=r.getMetaData().getColumnCount();
                    String prefix=table.equals("runs")?"'legacy','legacy-owner'":"'legacy'";
                    while(r.next()){
                        Object[] row=new Object[count];
                        for(int i=0;i<count;i++) {
                            Object value=r.getObject(i+1);
                            row[i]=value instanceof Clob?r.getString(i+1):value;
                        }
                        db.update("insert into "+table+" values("+prefix+",?".repeat(count)+")",row);
                    }
                }
            }
            try(var r=stmt.executeQuery("select id from apps where favorite=true")){
                while(r.next())db.update("insert into favorites values('legacy','legacy-owner',?)",r.getString(1));
            }
            String code=uuid();
            db.update("insert into invites values(?,?,null,'OWNER',?,'legacy-owner')",
                Accounts.digest(code),"legacy",Long.MAX_VALUE);
            Files.writeString(folder.resolve("claim.html"),"""
                <!doctype html><html lang="zh-CN"><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>FlowMind · 原工作空间</title>
                <style>body{max-width:30em;margin:14vh auto;padding:2rem;font:16px/1.8 system-ui;color:#14342e}
                a{display:inline-block;background:#007b65;color:white;padding:10px 20px;border-radius:9px;text-decoration:none}</style>
                <h1>认领原工作空间</h1>
                <p>这个入口仅供本机原空间所有者使用。请勿分享此文件或链接。完成注册后自动失效。</p>
                <a href="http://127.0.0.1:5173/#claim/%s" rel="noreferrer">设置邮箱和密码</a></html>
                """.formatted(code));
        }
    }
}
