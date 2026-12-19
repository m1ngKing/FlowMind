package dev.flowmind;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

@Configuration
class SecurityConfig {
    private static final String COOKIE = "fm_session";
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Sessions sessions;
    private final boolean secure;

    SecurityConfig(@Value("${flowmind.jwt-key}") String key, Sessions sessions,
                   @Value("${flowmind.secure-cookie:false}") boolean secure) {
        if (key.length()<32) throw new IllegalStateException("Configure FLOWMIND_JWT_KEY with a random secret");
        var secret = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8),"HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(secret));
        var verifier = NimbusJwtDecoder.withSecretKey(secret).macAlgorithm(MacAlgorithm.HS256).build();
        verifier.setJwtValidator(JwtValidators.createDefaultWithIssuer("flowmind"));
        this.decoder = verifier;
        this.sessions = sessions;
        this.secure = secure;
    }

    @Bean PasswordEncoder passwords() { return new BCryptPasswordEncoder(12); }

    void signIn(Actor user, HttpServletResponse response) {
        String session = Domain.uuid();
        Instant now = Instant.now();
        var payload = JwtClaimsSet.builder().issuer("flowmind").subject(user.id()).id(session)
            .issuedAt(now).expiresAt(now.plus(Sessions.LIFETIME))
            .claim("version",user.revision()).build();
        var jwt = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),payload));
        sessions.open(session,user);
        cookie(response,jwt.getTokenValue(),Sessions.LIFETIME.toSeconds());
    }

    void signOut(HttpServletRequest request,HttpServletResponse response) {
        cookie(response,"",0);
        var session = (String)request.getAttribute("flowmind.session");
        if(session!=null) sessions.close(session);
    }

    private void cookie(HttpServletResponse response,String token,long age) {
        response.addHeader(HttpHeaders.SET_COOKIE,ResponseCookie.from(COOKIE,token).path("/api")
            .httpOnly(true).secure(secure).sameSite("Strict").maxAge(age).build().toString());
    }

    private void reject(HttpServletResponse response,int status,String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"error\":\""+message+"\"}");
    }

    @Bean SecurityFilterChain security(HttpSecurity http,Accounts accounts,
            @Value("${flowmind.metrics-key:}") String metricsKey) throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName("fm_csrf");
        csrf.setCookieCustomizer(c -> c.path("/api").httpOnly(true).secure(secure).sameSite("Strict"));
        var authenticate = new OncePerRequestFilter() {
            protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
                    throws IOException,ServletException {
                var cookie = WebUtils.getCookie(req,COOKIE);
                if(cookie!=null) {
                    try {
                        var jwt = decoder.decode(cookie.getValue());
                        if(sessions.valid(jwt.getId(),jwt.getSubject())) {
                            var user = accounts.active(jwt.getSubject());
                            if(user!=null && user.revision()==((Number)jwt.getClaim("version")).intValue()) {
                                var auth = UsernamePasswordAuthenticationToken.authenticated(user,null,
                                    List.of(new SimpleGrantedAuthority("ROLE_"+user.role())));
                                SecurityContextHolder.getContext().setAuthentication(auth);
                                req.setAttribute("flowmind.session",jwt.getId());
                            }
                        }
                    } catch(JwtException | IllegalArgumentException invalid) {
                        cookie(res,"",0);
                    } catch(DataAccessException unavailable) {
                        reject(res,503,"登录服务暂不可用，请稍后重试");
                        return;
                    }
                }
                chain.doFilter(req,res);
            }
        };
        return http.sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(c -> c.csrfTokenRepository(csrf))
            .requestCache(c -> c.disable())
            .logout(c -> c.disable())
            .exceptionHandling(c -> c
                .authenticationEntryPoint((r,s,e) -> reject(s,401,"请先登录"))
                .accessDeniedHandler((r,s,e) -> reject(s,403,"没有权限或请求凭证已过期，请刷新后重试")))
            // A JWT is verified on every request, not a new login that should rotate CSRF state.
            .addFilterBefore(authenticate,AuthorizationFilter.class)
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET,"/actuator/prometheus").access((auth,ctx) -> {
                    String key=ctx.getRequest().getHeader("X-FlowMind-Metrics");
                    boolean allowed=metricsKey.length()>=32 && key!=null && java.security.MessageDigest.isEqual(
                        metricsKey.getBytes(StandardCharsets.UTF_8),key.getBytes(StandardCharsets.UTF_8));
                    return new org.springframework.security.authorization.AuthorizationDecision(allowed);
                })
                .requestMatchers(HttpMethod.GET,"/api/health","/api/auth/session").permitAll()
                .requestMatchers(HttpMethod.POST,"/api/auth/register","/api/auth/login","/api/auth/logout").permitAll()
                .requestMatchers(HttpMethod.GET,"/api/knowledge/**").authenticated()
                .requestMatchers(HttpMethod.POST,"/api/knowledge/search","/api/knowledge/compare","/api/knowledge/answers").authenticated()
                .requestMatchers("/api/knowledge/**").hasAnyRole("OWNER","ADMIN","EDITOR")
                .requestMatchers("/api/collaborations").hasAnyRole("OWNER","ADMIN")
                .requestMatchers("/api/weekly","/api/weekly/**").hasAnyRole("OWNER","ADMIN")
                .requestMatchers("/api/analytics").hasAnyRole("OWNER","ADMIN")
                .requestMatchers("/api/campaigns/*/review").hasAnyRole("OWNER","ADMIN")
                .requestMatchers("/api/campaigns","/api/campaigns/**").hasAnyRole("OWNER","ADMIN","EDITOR")
                .requestMatchers("/api/team/**").hasAnyRole("OWNER","ADMIN")
                .requestMatchers("/api/desk/**").hasAnyRole("OWNER","ADMIN")
                .requestMatchers(HttpMethod.POST,"/api/tickets/**").hasAnyRole("OWNER","ADMIN","EDITOR")
                .requestMatchers(HttpMethod.POST,"/api/apps/*/publish").hasAnyRole("OWNER","ADMIN")
                .requestMatchers(HttpMethod.PUT,"/api/apps/*/favorite").authenticated()
                .requestMatchers("/api/apps","/api/apps/**","/api/docs","/api/docs/**").hasAnyRole("OWNER","ADMIN","EDITOR")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll()).build();
    }
}
