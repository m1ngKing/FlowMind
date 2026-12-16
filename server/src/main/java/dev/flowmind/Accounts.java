package dev.flowmind;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Domain.*;
import static dev.flowmind.Actor.Role;

@Service
class Accounts {
    record Registration(String email,String password,String name,String organization,String invite) {}
    record Login(String email,String password) {}
    record Invite(String email,Role role) {}
    record Change(Role role,boolean enabled) {}
    record Member(String id,String email,String name,Role role,boolean enabled) {}
    record Pending(String email,Role role,long expires) {}

    private final JdbcTemplate db;
    private final Workspace workspace;
    private final PasswordEncoder passwords;
    private final Sessions sessions;
    private final String dummy;

    Accounts(JdbcTemplate db,Workspace workspace,PasswordEncoder passwords,Sessions sessions) {
        this.db=db;
        this.workspace=workspace;
        this.passwords=passwords;
        this.sessions=sessions;
        this.dummy=passwords.encode(uuid());
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private String email(String input) {
        String mail=required(input,254,"邮箱").toLowerCase(Locale.ROOT);
        if(!mail.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw bad("请输入有效的邮箱地址");
        return mail;
    }

    private String hash(String raw) {
        if(raw==null||raw.isBlank()||raw.length()<10||raw.getBytes(StandardCharsets.UTF_8).length>72)
            throw bad("密码至少 10 个字符，且不超过 72 个 UTF-8 字节");
        return passwords.encode(raw);
    }

    Actor active(String id) {
        return db.query("""
            select a.*,o.title from accounts a join organizations o on o.id=a.org_id
            where a.id=? and a.enabled=true
            """,(r,i)->new Actor(id,r.getString("org_id"),r.getString("email"),r.getString("display_name"),
            r.getString("title"),Role.valueOf(r.getString("member_role")),r.getInt("revision")),id)
            .stream().findFirst().orElse(null);
    }

    Actor login(Login input) {
        String mail=email(input.email());
        sessions.limit(mail);
        record Credentials(String id,String hash,int revision) {}
        var found=db.query("select id,password_hash,revision from accounts where email=? and enabled=true",
            (r,i)->new Credentials(r.getString(1),r.getString(2),r.getInt(3)),mail).stream().findFirst();
        String pass=Objects.toString(input.password(),"");
        if(pass.getBytes(StandardCharsets.UTF_8).length>72 ||
           !passwords.matches(pass,found.map(Credentials::hash).orElse(dummy)) || found.isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"邮箱或密码错误，或账号已被停用");
        var actor=active(found.get().id());
        if(actor==null || actor.revision()!=found.get().revision())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账号信息已变更，请重新登录");
        sessions.clear(mail);
        return actor;
    }

    @Transactional
    public Actor register(Registration input) {
        String mail=email(input.email());
        String name=required(input.name(),16,"显示名称");
        String password=hash(input.password());
        String id=uuid(), org=uuid();
        Role role=Role.OWNER;
        boolean create=input.invite()==null||input.invite().isBlank();
        if(create){
            db.update("insert into organizations values(?,?)",org,required(input.organization(),48,"企业名称"));
        } else {
            String key=digest(required(input.invite(),128,"邀请码"));
            var ticket=db.queryForList("select * from invites where code_hash=? and expires>? for update",
                key,System.currentTimeMillis());
            if(ticket.isEmpty())throw bad("邀请已失效或已使用");
            var t=ticket.getFirst();
            role=Role.valueOf((String)t.get("member_role"));
            org=(String)t.get("org_id");
            if(role!=Role.OWNER && !mail.equals(t.get("email")))throw bad("请使用受邀邮箱注册");
            db.update("delete from invites where code_hash=?",key);
            if(role==Role.OWNER){
                if(db.update("""
                    update accounts set email=?,password_hash=?,display_name=?,enabled=true
                    where org_id=? and id='legacy-owner' and email is null
                    """,mail,password,name,org)!=1) throw bad("原工作空间已经认领");
                return active("legacy-owner");
            }
        }
        db.update("""
            insert into accounts(id,org_id,email,password_hash,display_name,member_role,enabled)
            values(?,?,?,?,?,?,true)
            """,id,org,mail,password,name,role.name());
        if(create) workspace.seed(org);
        return active(id);
    }

    @Transactional
    public void password(Actor me,String previous,String next) {
        sessions.limit(me.email());
        var old=db.queryForObject("select password_hash from accounts where id=? for update",String.class,me.id());
        if(previous==null||previous.getBytes(StandardCharsets.UTF_8).length>72||!passwords.matches(previous,old))
            throw bad("原密码不正确");
        db.update("update accounts set password_hash=?,revision=revision+1 where id=?", hash(next),me.id());
        sessions.clear(me.email());
    }

    private void manageable(Actor me,Role role) {
        if(role==null || role==Role.OWNER || (role==Role.ADMIN && me.role()!=Role.OWNER))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"不能操作该角色");
    }

    Map<String, Object> team(Actor me){
        var members=db.query("select * from accounts where org_id=? order by display_name",
            (r,i)->new Member(r.getString("id"),r.getString("email"),r.getString("display_name"),
                Role.valueOf(r.getString("member_role")),r.getBoolean("enabled")),me.org());
        var pending=db.query("select * from invites where org_id=? and expires>? order by expires desc",
            (r,i)->new Pending(r.getString("email"),Role.valueOf(r.getString("member_role")),r.getLong("expires")),
            me.org(),System.currentTimeMillis());
        return Map.of("members",members,"pending",pending);
    }

    @Transactional
    public String invite(Actor me, Invite invite) {
        manageable(me,invite.role());
        String mail=email(invite.email());
        if(db.queryForObject("select count(*) from accounts where email=?",Integer.class,mail)!=0)
            throw bad("该邮箱已注册，每个账号只能加入一家企业");
        db.update("delete from invites where org_id=? and email=? and expires<=?",me.org(),mail,System.currentTimeMillis());
        String code=uuid();
        db.update("insert into invites values(?,?,?,?,?,?)",digest(code),me.org(),mail,
            invite.role().name(),System.currentTimeMillis()+86400000L,me.id());
        return code;
    }

    void revoke(Actor me,Invite invite) {
        manageable(me,invite.role());
        if(db.update("delete from invites where org_id=? and email=? and member_role=?",
                me.org(), email(invite.email()),invite.role().name())!=1)throw bad("邀请不存在");
    }

    @Transactional
    public void change(Actor me,String id,Change change) {
        manageable(me,change.role());
        var current=db.query("select member_role from accounts where org_id=? and id=? for update",
            (r,i)->Role.valueOf(r.getString(1)),me.org(),id).stream().findFirst().orElseThrow(()->bad("成员不存在"));
        manageable(me,current);
        db.update("update accounts set member_role=?,enabled=?,revision=revision+1 where org_id=? and id=?",
            change.role().name(),change.enabled(),me.org(),id);
        db.update("delete from invites where org_id=? and issuer=?",me.org(),id);
    }
}
