package dev.flowmind;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.io.*;
import java.nio.charset.Charset;
import java.util.*;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;

@Service
class GmailTransport {
    record Letter(String id, String sender, String subject, String body, long received, String messageId,
                  String blocked, boolean verified, boolean complete) {}
    record Batch(long validity, long latest, List<Letter> letters) {}

    private Session session() {
        var props = new Properties();
        for(String protocol : List.of("imaps","smtps")) {
            String key = "mail."+protocol+".";
            props.put(key+"ssl.checkserveridentity","true");
            for(String option : List.of("connectiontimeout","timeout","writetimeout")) props.put(key+option,"12000");
        }
        props.put("mail.imaps.peek","true");
        props.put("mail.imaps.fetchsize","65536");
        props.put("mail.smtps.quitwait","false");
        return Session.getInstance(props);
    }

    void smtp(String address,String secret,Letter original,String reply) throws MessagingException {
        var session=session();
        try(var transport=session.getTransport("smtps")) {
            transport.connect("smtp.gmail.com",465,address,secret);
            if(original==null) return; // Login check only.
            var message=outgoing(address,original,reply);
            transport.sendMessage(message,message.getAllRecipients());
        }
    }

    MimeMessage outgoing(String address,Letter original,String reply) throws MessagingException {
        var session=session();
        var message=new MimeMessage(session);
        message.setFrom(new InternetAddress(address,true));
        message.setRecipient(Message.RecipientType.TO,new InternetAddress(original.sender(),true));
        message.setSubject("Re: "+original.subject(),"UTF-8");
        message.setText(reply,"UTF-8");
        message.setHeader("Auto-Submitted","auto-replied");
        message.setHeader("X-Auto-Response-Suppress","All");
        if(!original.messageId().isEmpty()) {
            message.setHeader("In-Reply-To",original.messageId());
            message.setHeader("References",original.messageId());
        }
        message.saveChanges();
        return message;
    }

    Batch fetch(String address,String secret,Batch previous) throws MessagingException,IOException {
        try(var store=session().getStore("imaps")) {
            store.connect("imap.gmail.com",993,address,secret);
            try(var inbox=store.getFolder("INBOX")) {
                inbox.open(Folder.READ_ONLY);
                var ids=(UIDFolder)inbox;
                long validity=ids.getUIDValidity();
                int n=inbox.getMessageCount();
                if(n==0) return new Batch(validity,0,List.of());
                var messages=inbox.getMessages(Math.max(1,n-19),n);
                var profile=new FetchProfile();
                profile.add(UIDFolder.FetchProfileItem.UID);
                profile.add(FetchProfile.Item.ENVELOPE);
                profile.add(FetchProfile.Item.SIZE);
                for(String h:HEADERS) profile.add(h);
                inbox.fetch(messages,profile);
                var list=new ArrayList<Letter>();
                long latest=0;
                for(var m:messages) {
                    long uid=ids.getUID(m);
                    if(uid<=0) continue;
                    latest=Math.max(latest,uid);
                    String id=validity+"-"+uid;
                    var cached=previous.letters().stream().filter(l->l.id().equals(id)).findFirst();
                    if(cached.isPresent()) list.add(cached.get());
                    else list.add(parse(m,address,id));
                }
                return new Batch(validity,latest,List.copyOf(list.reversed()));
            }
        }
    }
    private static final List<String> HEADERS=List.of("Message-ID","Authentication-Results","Auto-Submitted",
        "List-Id","List-Unsubscribe","Precedence","Return-Path","X-Auto-Response-Suppress","X-Autoreply","X-Autorespond",
        "In-Reply-To","References");
    private static String header(Message m,String name) throws MessagingException {
        var values=m.getHeader(name);
        return values==null||values.length==0?"":MimeUtility.unfold(values[0]).strip();
    }
    private static String single(Address[] addresses) {
        if(addresses==null || addresses.length!=1 || !(addresses[0] instanceof InternetAddress a))return "";
        String value=a.getAddress();
        if(value==null || !value.matches("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.-]+"))return "";
        return value.toLowerCase(Locale.ROOT);
    }
    private static String guard(Message m,String sender,String me) throws MessagingException {
        if(sender.isEmpty() || sender.equalsIgnoreCase(me) || !single(m.getReplyTo()).equals(sender))
            return "本人、发件人不明或回复地址不一致";
        if(sender.matches(".*(no[._-]?reply|do[._-]?not[._-]?reply|mailer-daemon|postmaster).*")
                || header(m,"Return-Path").equals("<>")) return "系统邮箱或退信";
        for(String name:HEADERS.subList(2,10)) {
            if(name.equals("Return-Path"))continue;
            if(!header(m,name).isEmpty())return "自动邮件或群发通知";
        }
        return "";
    }
    static Letter parse(Message m,String me,String id) throws MessagingException,IOException {
        String sender=single(m.getFrom());
        String block=guard(m,sender,me);
        String subject=Objects.toString(m.getSubject(),"").replaceAll("[\\p{Cntrl}]"," ").strip();
        if(subject.length()>200) subject=subject.substring(0,200);
        String mid=header(m,"Message-ID");
        if(!mid.matches("<[^\\s<>]{1,240}>"))mid="";
        String auth=header(m,"Authentication-Results").toLowerCase(Locale.ROOT);
        String domain=sender.substring(sender.indexOf('@')+1);
        boolean verified=!mid.isEmpty() && auth.startsWith("mx.google.com;")
            && Pattern.compile(";\\s*dmarc=pass\\b[^;]*\\bheader\\.from="+Pattern.quote(domain)+"(?:\\s|;|$)").matcher(auth).find()
            && single(m.getAllRecipients()).equals(me)
            && header(m,"In-Reply-To").isEmpty() && header(m,"References").isEmpty()
            && !subject.matches("(?i)^(re|fw|fwd|回复|自动回复)[:：].*");
        var received=m.getReceivedDate();
        String body="";
        if(m.getSize()>=0 && m.getSize()<=512*1024) {
            try {body=text(m,0).strip().replace("\0","");}
            catch(IllegalArgumentException | UnsupportedEncodingException ignored) { /* keep headers only */ }
        }
        boolean complete=!body.isBlank() && body.length()<=4000;
        if(body.length()>4000)body=body.substring(0,4000);
        return new Letter(id,sender,subject,body,received==null?0:received.getTime(),mid,block,verified,complete);
    }
    private static String text(Part p,int depth) throws MessagingException,IOException {
        if(depth>4 || Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition()) || p.getFileName()!=null)return "";
        if(p.isMimeType("multipart/*")) {
            var parts=(Multipart)p.getContent();
            for(int i=0;i<Math.min(parts.getCount(),12);i++) {
                String body=text(parts.getBodyPart(i),depth+1);
                if(!body.isBlank())return body;
            }
        }
        if(!p.isMimeType("text/plain") && !p.isMimeType("text/html"))return "";
        String charset=new ContentType(p.getContentType()).getParameter("charset");
        try(var stream=p.getInputStream()) {
            var body=new String(stream.readNBytes(65536),Charset.forName(charset==null?"UTF-8":MimeUtility.javaCharset(charset)));
            return p.isMimeType("text/html")?Jsoup.parse(body).text():body;
        }
    }
}
