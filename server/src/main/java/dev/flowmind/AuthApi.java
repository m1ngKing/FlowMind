package dev.flowmind;

import jakarta.servlet.http.*;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static dev.flowmind.Actor.current;

@RestController
@RequestMapping("/api")
class AuthApi {
    private final Accounts accounts;
    private final SecurityConfig security;
    AuthApi(Accounts accounts,SecurityConfig security){
        this.accounts=accounts;
        this.security=security;
    }

    record Session(Actor user,String csrf) {}
    record Password(String previous,String next) {}

    @GetMapping("/auth/session")
    Session session(Authentication auth,CsrfToken csrf) {
        return new Session(auth==null ? null : current(),csrf.getToken());
    }

    @PostMapping("/auth/register")
    @org.springframework.transaction.annotation.Transactional
    Actor register(@RequestBody Accounts.Registration input,HttpServletResponse response) {
        try {
            var user=accounts.register(input);
            security.signIn(user,response);
            return user;
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"此邮箱已注册，请登录");
        }
    }

    @PostMapping("/auth/login")
    Actor login(@RequestBody Accounts.Login input,HttpServletResponse response) {
        var user=accounts.login(input);
        security.signIn(user,response);
        return user;
    }

    @PostMapping("/auth/logout")
    void logout(HttpServletRequest request,HttpServletResponse response) {
        security.signOut(request,response);
    }

    @PutMapping("/auth/password")
    void password(@RequestBody Password change,HttpServletRequest request,HttpServletResponse response) {
        accounts.password(current(),change.previous(),change.next());
        security.signOut(request,response);
    }

    @GetMapping("/team")
    Map<String,Object> team() { return accounts.team(current()); }

    @PostMapping("/team/invites")
    Map<String,String> invite(@RequestBody Accounts.Invite input) {
        try { return Map.of("code",accounts.invite(current(),input)); }
        catch(DuplicateKeyException e) { throw Domain.bad("待接受的邀请已存在，请先撤销原邀请"); }
    }

    @DeleteMapping("/team/invites")
    void revoke(@RequestBody Accounts.Invite input) { accounts.revoke(current(),input); }

    @PutMapping("/team/members/{id}")
    void change(@PathVariable String id,@RequestBody Accounts.Change input) {
        accounts.change(current(),id,input);
    }
}
