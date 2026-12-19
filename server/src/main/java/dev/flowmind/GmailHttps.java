package dev.flowmind;

import com.fasterxml.jackson.databind.*;
import jakarta.mail.*;
import jakarta.mail.internet.MimeMessage;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import static dev.flowmind.GmailTransport.*;

@Service
class GmailHttps {
    private static final String BASE="https://gmail.googleapis.com/gmail/v1/users/me/";
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ObjectMapper json;

    GmailHttps(ObjectMapper json) {this.json=json;}

    private JsonNode request(String token,String path,byte[] post) throws IOException,MessagingException {
        var builder=HttpRequest.newBuilder(URI.create(BASE+path)).timeout(Duration.ofSeconds(15))
            .header("Authorization","Bearer "+token);
        if(post!=null)builder.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofByteArray(post));
        try {
            var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofInputStream());
            try(var in=response.body()) {
                if(response.statusCode()==401 || response.statusCode()==403)throw new AuthenticationFailedException();
                if(response.statusCode()!=200)throw new IOException();
                int max=3*1024*1024;
                var bytes=in.readNBytes(max+1);
                if(bytes.length>max)throw new IOException();
                return json.readTree(bytes);
            }
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException();
        }
    }
    String account(String token) throws IOException,MessagingException {
        return request(token,"profile",null).path("emailAddress").asText();
    }
    Batch fetch(String address,String token,Batch previous) throws MessagingException,IOException {
        var ids=request(token,"messages?labelIds=INBOX&maxResults=20",null);
        var letters=new ArrayList<Letter>();
        for(var item:ids.path("messages")) {
            String id=item.path("id").asText();
            if(!id.matches("[a-zA-Z0-9_-]{1,80}"))continue;
            var cached=previous.letters().stream().filter(l->l.id().equals(id)).findFirst();
            if(cached.isPresent())letters.add(cached.get());
            else letters.add(parseMessage(address,request(token,"messages/"+id+"?format=full",null)));
        }
        return new Batch(1,0,List.copyOf(letters));
    }
    static Letter parseMessage(String address,JsonNode message) throws MessagingException,IOException {
        var payload=message.path("payload");
        var headers=new MimeMessage(Session.getInstance(new Properties()));
        for(var h:payload.path("headers")) {
            String name=h.path("name").asText();
            if(name.matches("[a-zA-Z0-9-]+"))
                headers.addHeader(name,h.path("value").asText().replaceAll("[\\r\\n]+"," "));
        }
        var parsed=GmailTransport.parse(headers,address,message.path("id").asText());
        String body=body(payload,0).strip();
        return new Letter(parsed.id(),parsed.sender(),parsed.subject(),body.substring(0,Math.min(4000,body.length())),
            message.path("internalDate").asLong(),parsed.messageId(),parsed.blocked(),parsed.verified(),!body.isBlank() && body.length()<=4000);
    }
    private static String body(JsonNode part,int depth) {
        if(depth>5 || !part.path("filename").asText().isBlank())return "";
        String type=part.path("mimeType").asText();
        if(type.startsWith("multipart/")) {
            for(var child:part.path("parts")) {
                var text=body(child,depth+1);
                if(!text.isBlank())return text;
            }
        }
        if(!type.equals("text/plain") && !type.equals("text/html"))return "";
        var encoded=part.path("body").path("data").asText();
        if(encoded.length()>700000)return "";
        String text=new String(Base64.getUrlDecoder().decode(encoded),StandardCharsets.UTF_8);
        return type.equals("text/html")?Jsoup.parse(text).text():text;
    }
    void send(String token,MimeMessage message) throws MessagingException,IOException {
        var data=new ByteArrayOutputStream();
        message.writeTo(data);
        String raw=Base64.getUrlEncoder().withoutPadding().encodeToString(data.toByteArray());
        var sent=request(token,"messages/send",json.writeValueAsBytes(Map.of("raw",raw)));
        if(sent.path("id").asText().isBlank())throw new IOException();
    }
}
