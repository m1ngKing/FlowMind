package dev.flowmind;

import jakarta.mail.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import static dev.flowmind.Domain.*;
import static dev.flowmind.GmailTransport.*;

@RestController
@RequestMapping("/api/mail")
class MailApi {
    private final GmailTransport gmail;
    private final GmailHttps https;
    private final Workspace store;
    private final Sessions sessions;
    private final JdbcTemplate db;
    private final Map<String,Box> boxes=new ConcurrentHashMap<>();

    MailApi(GmailHttps https, GmailTransport gmail, Workspace store, Sessions sessions, JdbcTemplate db) {
        this.https=https;
        this.gmail=gmail;
        this.store=store;
        this.sessions=sessions;
        this.db=db;
    }

    record Login(String address,String password) {}
    record Rule(boolean enabled,String sender,String template) {}
    record Reply(String id,String text) {}
    record Row(String id,String sender,String subject,String body,long received,boolean complete,
               String category,String reason,String blocked,String state,String draft) {}
    record View(String address,List<Row> messages,Rule rule,long synced,String notice) {}
    private static final Rule OFF=new Rule(false,"","您好，邮件已收到，我会尽快查看并回复。谢谢！");
    private static final class Box {
        final String address, secret;
        final boolean oauth;
        Batch batch=new Batch(0,0,List.of());
        Rule rule=OFF;
        volatile long synced;
        long enabledAt;
        String notice="";
        Box(String address,String secret,boolean oauth) {this.oauth=oauth; this.address=address; this.secret=secret;}
    }

    @org.springframework.context.event.EventListener
    void closed(Sessions.Closed event) { boxes.remove(event.id()); }

    @Scheduled(fixedDelay=60000)
    void purge() {
        boxes.entrySet().removeIf(e->expired(e.getValue()));
    }
    private boolean expired(Box box) { return System.currentTimeMillis()-box.synced>1800000; }
    private Box require(String session) {
        var box=boxes.get(session);
        if(box==null || expired(box)) throw bad("邮箱连接已过期，请重新连接");
        return box;
    }
    @GetMapping
    View status(@RequestAttribute("flowmind.session") String session) {
        var box=boxes.get(session);
        if(box==null || expired(box))return new View("",List.of(),OFF,0,"");
        synchronized(box){return view(box);}
    }
    @PostMapping("/connect")
    View connect(@RequestAttribute("flowmind.session") String session,@RequestBody Login login) {
        String email=required(login.address(),128,"邮箱").toLowerCase(Locale.ROOT);
        String password=required(login.password(),32,"应用专用密码").replace(" ","");
        if(!email.matches("[a-z0-9.]+@gmail\\.com") || !password.matches("[a-zA-Z0-9]{16}"))
            throw bad("请输入 Gmail 地址和 16 位应用专用密码");
        sessions.limit("mail:"+Actor.current().id());
        var box=new Box(email,password,false);
        fetch(box);
        try {
            gmail.smtp(email,password,null,null);
        } catch(MessagingException ex) {throw bad("SMTP 登录失败，请检查发信连接和 Google 应用专用密码");}
        var result=view(box);
        boxes.put(session,box);
        sessions.clear("mail:"+Actor.current().id());
        return result;
    }
    record Grant(String address,String token) {}
    @PostMapping("/google")
    View google(@RequestAttribute("flowmind.session") String session,@RequestBody Grant grant) {
        String token=required(grant.token(),4096,"授权信息");
        if(!token.matches("[a-zA-Z0-9_.~+/=-]+"))throw bad("授权信息格式无效");
        sessions.limit("mail:"+Actor.current().id());
        try {
            String email=https.account(token).toLowerCase(Locale.ROOT);
            if(!email.endsWith("@gmail.com") || !email.equalsIgnoreCase(grant.address()))
                throw bad("授权账号与填写的 Gmail 不符，请重新选择");
            var box=new Box(email,token,true);
            fetch(box);
            var result=view(box);
            boxes.put(session,box);
            sessions.clear("mail:"+Actor.current().id());
            return result;
        } catch(IOException|MessagingException ex) {
            throw bad("Google 授权验证未通过，请检查 Gmail API 和读取权限");
        }
    }
    @DeleteMapping
    void disconnect(@RequestAttribute("flowmind.session") String session) {
        boxes.remove(session);
    }

    private void fetch(Box box) {
        try {
            box.batch=box.oauth?https.fetch(box.address,box.secret,box.batch):gmail.fetch(box.address,box.secret,box.batch);
            box.synced=System.currentTimeMillis();
        } catch(AuthenticationFailedException e) {
            if(box.oauth)throw bad("Google 授权已过期，请重新连接");
            throw bad("Gmail 拒绝登录，请检查邮箱、两步验证与应用专用密码");
        } catch(MessagingException|IOException e) {
            if(box.oauth)throw bad("Gmail API 同步失败，请稍后再试");
            throw bad("未能读取 Gmail，请检查 IMAP 网络连接和授权后重试");
        }
    }
    @PutMapping("/rule")
    View rule(@RequestAttribute("flowmind.session") String session,@RequestBody Rule rule) {
        var box=require(session);
        synchronized(box) {
            if(!rule.enabled()) box.rule=OFF;
            else {
                var sender=required(rule.sender(),254,"允许的发件人").toLowerCase(Locale.ROOT);
                if(!sender.matches("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}") || sender.equals(box.address))
                    throw bad("请指定一个其他人的完整邮箱地址");
                var template=required(rule.template(),500,"自动回复内容");
                fetch(box); // Establish a fresh baseline. Never reply to existing messages.
                box.rule=new Rule(true,sender,template);
                box.enabledAt=box.synced;
            }
            return view(box);
        }
    }

    @PostMapping("/sync")
    View sync(@RequestAttribute("flowmind.session") String session) {
        var box=require(session);
        synchronized(box) {
            var previous=box.batch;
            fetch(box);
            box.notice="";
            if(box.rule.enabled() && previous.validity()!=box.batch.validity()) {
                box.rule=OFF;
                box.notice="邮箱编号已重置，请重新启用自动回复";
            }
            if(box.rule.enabled()) {
                var config=keywords();
                for(var letter:box.batch.letters()) {
                    if(!letter.verified() || !letter.complete() || !letter.sender().equals(box.rule.sender())
                        || !letter.blocked().isEmpty() || letter.received()<=box.enabledAt
                        || letter.received()>box.synced || letter.received()<box.synced-1800000
                        || previous.letters().stream().anyMatch(old->old.id().equals(letter.id()))
                        || (!box.oauth && Long.parseLong(letter.id().split("-")[1])<=previous.latest())
                        || junk(classify(letter,config)) || !state(box,letter).isEmpty())continue;
                    if(boxes.get(session)!=box) break;
                    if(send(box,letter,box.rule.template())) box.notice="已自动回复 1 封新邮件，其余邮件请人工查看";
                    else box.notice="发送结果待核实，请查看 Gmail 已发送邮件";
                    break;
                }
            }
            return view(box);
        }
    }

    @PostMapping("/reply")
    View reply(@RequestAttribute("flowmind.session") String session,@RequestBody Reply reply) {
        var box=require(session);
        synchronized(box) {
            var letter=box.batch.letters().stream().filter(l->key(box,l).equals(reply.id())).findFirst()
                .orElseThrow(()->bad("邮件已不在当前列表中，请刷新"));
            if(!letter.blocked().isEmpty() || junk(classify(letter,keywords())))throw bad("此邮件已禁止回复");
            box.notice=send(box,letter,required(reply.text(),2000,"回复内容"))
                ?"回复已发送":"发送结果待核实，请查看 Gmail 已发送邮件";
            return view(box);
        }
    }

    private String key(Box box,Letter letter) {
        String identity=letter.messageId().isEmpty()?letter.id():letter.messageId();
        return Accounts.digest(box.address+"\n"+identity);
    }
    private String state(Box box,Letter letter) {
        return db.query("select state from mail_receipts where message_key=?",(rs,i)->rs.getString(1),key(box,letter))
            .stream().findFirst().orElse("");
    }
    private boolean send(Box box,Letter letter,String body) {
        String key=key(box,letter);
        try {
            db.update("insert into mail_receipts(message_key,state,claimed_at) values(?,'pending',?)",key,System.currentTimeMillis());
        } catch(DuplicateKeyException duplicate) {throw bad("该邮件已处理，请勿重复发送");}
        try {
            if(box.oauth) https.send(box.secret,gmail.outgoing(box.address,letter,body));
            else gmail.smtp(box.address,box.secret,letter,body);
            db.update("update mail_receipts set state='sent' where message_key=?",key);
            return true;
        } catch(MessagingException|IOException unknown) {
            box.rule=OFF;
            return false; // SMTP may have accepted DATA before disconnecting.
        }
    }
    private String keywords() {
        return store.get("mail").nodes().stream().filter(n->n.type().equals("classify")).map(Node::config)
            .findFirst().orElse("紧急 故障 投诉 退款");
    }
    private MailRules classify(Letter l,String config) {
        return MailRules.classify(l.subject()+"\n"+l.body(),config);
    }
    private boolean junk(MailRules result) {return result.category().equals("疑似垃圾");}
    private View view(Box box) {
        var config=keywords();
        var rows=box.batch.letters().stream().map(l->{
            var result=classify(l,config);
            var blocked=junk(result)?"疑似垃圾邮件已禁止回复":l.blocked();
            var draft=result.category().equals("高优先级")?"您好，您的邮件已收到，我会优先核实相关情况并尽快回复。":OFF.template();
            return new Row(key(box,l),l.sender(),l.subject(),l.body(),l.received(),l.complete(),result.category(),
                result.reason(),blocked,state(box,l),blocked.isEmpty()?draft:"");
        }).toList();
        return new View(box.address,rows,box.rule,box.synced,box.notice);
    }
}
