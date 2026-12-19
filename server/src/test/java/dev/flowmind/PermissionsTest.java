package dev.flowmind;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static dev.flowmind.Domain.uuid;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:access")
@AutoConfigureMockMvc
class PermissionsTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean Sessions sessions;

    @BeforeEach void allowRedisSession() {
        when(sessions.valid(anyString(),anyString())).thenReturn(true);
    }

    record Client(Actor actor,Cookie cookie) {}

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request,Object data) throws Exception {
        return request.with(csrf()).contentType(APPLICATION_JSON).content(json.writeValueAsBytes(data));
    }

    private Client register(String email,String invite) throws Exception {
        var data=new Accounts.Registration(email,uuid(),"测试成员","测试空间",invite);
        var response=mvc.perform(body(post("/api/auth/register"),data)).andExpect(status().isOk())
            .andReturn().getResponse();
        var cookie=response.getCookie("fm_session");
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly());
        return new Client(json.readValue(response.getContentAsByteArray(),Actor.class),cookie);
    }

    private Client owner() throws Exception { return register(uuid()+"@example.org",null); }

    private String invite(Client owner,String email,String role) throws Exception {
        var request=post("/api/team/invites").cookie(owner.cookie());
        var response=mvc.perform(body(request,Map.of("email",email,"role",role)))
            .andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).get("code").asText();
    }

    @Test void avatarIsPrivateValidatedAndRemovable() throws Exception {
        var first=owner();
        var mail=uuid()+"@example.org";
        var other=register(mail,invite(first,mail,"VIEWER"));
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(192,192,1),"jpeg",bytes);
        String photo="data:image/jpeg;base64,"+java.util.Base64.getEncoder().encodeToString(bytes.toByteArray());
        var path="/api/profile";
        mvc.perform(body(put(path).cookie(first.cookie),Map.of("name","林晓","avatar",photo))).andExpect(status().isOk());
        mvc.perform(body(put(path).cookie(first.cookie),Map.of("name","小林"))).andExpect(status().isOk());
        for (String invalid : java.util.List.of("https://example.org/photo","data:image/jpeg;base64,YQ==","x".repeat(100000))) {
            mvc.perform(body(put(path).cookie(first.cookie),Map.of("name","错误","avatar",invalid)))
                .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/workspace").cookie(first.cookie)).andExpect(jsonPath("$.name").value("小林"))
            .andExpect(jsonPath("$.avatar").value(org.hamcrest.Matchers.startsWith("data:image/jpeg;base64,")));
        mvc.perform(get("/api/workspace").cookie(other.cookie)).andExpect(jsonPath("$.avatar").value(""));
        mvc.perform(body(put(path).cookie(first.cookie),Map.of("name","小林","avatar",""))).andExpect(status().isOk());
        mvc.perform(get("/api/workspace").cookie(first.cookie)).andExpect(jsonPath("$.avatar").value(""));
    }

    @Test void anonymousAndMissingCsrfAreRejected() throws Exception {
        mvc.perform(get("/api/workspace")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/apps/support/publish").cookie(owner().cookie())).andExpect(status().isForbidden());
    }

    @Test void ordersArePrivateEvenInsideTheSameOrganization() throws Exception {
        var buyer=owner();
        var other=owner();
        var mail=uuid()+"@example.org";
        var viewer=register(mail,invite(buyer,mail,"VIEWER"));
        var result=mvc.perform(post("/api/orders/examples").cookie(buyer.cookie).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse();
        String number=json.readTree(result.getContentAsByteArray()).get(0).get("number").asText();
        String path="/api/orders/"+number;
        mvc.perform(get(path+"/shipment").cookie(buyer.cookie)).andExpect(status().isOk());
        for(var member:java.util.List.of(other,viewer)) {
            mvc.perform(get(path).cookie(member.cookie)).andExpect(status().isNotFound());
            mvc.perform(get(path+"/shipment").cookie(member.cookie)).andExpect(status().isNotFound());
            mvc.perform(get("/api/orders").cookie(member.cookie)).andExpect(jsonPath("$").isEmpty());
        }
        mvc.perform(body(post("/api/tickets/"+uuid()+"/confirm").cookie(viewer.cookie),
            Map.of("confirmed",true,"reason","测试"))).andExpect(status().isForbidden());
    }

    @Test void organizationsCanUseSameAppIdsWithoutSharingChanges() throws Exception {
        var first=owner();
        var second=owner();
        assertNotEquals(first.actor.org(),second.actor.org());
        mvc.perform(post("/api/apps/support/publish").cookie(first.cookie).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/workspace").cookie(second.cookie))
            .andExpect(jsonPath("$.apps[?(@.version > 0)]").isEmpty());
        mvc.perform(body(put("/api/team/members/"+first.actor.id()).cookie(second.cookie),
            Map.of("role","VIEWER","enabled",false))).andExpect(status().isBadRequest());
    }

    @Test void inviteBindsEmailAndRoleThenChangeInvalidatesJwt() throws Exception {
        var owner=owner();
        var mail=uuid()+"@example.org";
        var code=invite(owner,mail,"VIEWER");
        var wrong=new Accounts.Registration("other@example.org",uuid(),"测试","企业",code);
        mvc.perform(body(post("/api/auth/register"),wrong)).andExpect(status().isBadRequest());
        var member=register(mail,code);
        assertEquals(owner.actor.org(),member.actor.org());
        mvc.perform(body(post("/api/auth/register"),wrong)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value("邀请已失效或已使用"));
        mvc.perform(get("/api/team").cookie(member.cookie)).andExpect(status().isForbidden());
        mvc.perform(get("/api/desk/tickets").cookie(member.cookie)).andExpect(status().isForbidden());
        mvc.perform(post("/api/desk/tickets/other/claim").cookie(member.cookie).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/knowledge/files/other").cookie(member.cookie).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/knowledge/files").cookie(member.cookie).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(get("/api/knowledge/files").cookie(member.cookie)).andExpect(status().isOk());
        mvc.perform(post("/api/docs").cookie(member.cookie).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(body(put("/api/apps/support/favorite").cookie(member.cookie),true)).andExpect(status().isOk());
        mvc.perform(get("/api/workspace").cookie(owner.cookie)).andExpect(jsonPath("$.apps[?(@.favorite == true)]").isEmpty());
        mvc.perform(body(put("/api/team/members/"+member.actor.id()).cookie(owner.cookie),
            Map.of("role","EDITOR","enabled",true))).andExpect(status().isOk());
        mvc.perform(get("/api/workspace").cookie(member.cookie)).andExpect(status().isUnauthorized());
    }

    @Test void administratorCannotAssignAdminOrModifyOwner() throws Exception {
        var owner=owner();
        var mail=uuid()+"@example.org";
        var admin=register(mail,invite(owner,mail,"ADMIN"));
        mvc.perform(body(post("/api/team/invites").cookie(admin.cookie),
            Map.of("email","another@example.org","role","ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(body(put("/api/team/members/"+owner.actor.id()).cookie(admin.cookie),
            Map.of("role","EDITOR","enabled",false))).andExpect(status().isForbidden());
    }
}
