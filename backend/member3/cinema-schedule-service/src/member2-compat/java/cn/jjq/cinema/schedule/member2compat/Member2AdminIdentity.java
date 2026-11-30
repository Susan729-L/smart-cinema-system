package cn.jjq.cinema.schedule.member2compat;

import cn.jjq.cinema.schedule.integration.AdminIdentityPort;
import edu.cinema.security.CinemaSecurityAutoConfiguration;
import edu.cinema.security.CurrentUser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** Small member3 bridge; the actual member2 decoder, roles and fixed SecurityFilterChain remain unchanged. */
@Component @ConditionalOnProperty(name="cinema.security-mode",havingValue="member2-compat")
public class Member2AdminIdentity implements AdminIdentityPort {
    public Member2AdminIdentity(CinemaSecurityAutoConfiguration actualComponent) { }
    @Override public boolean isAuthenticatedAdmin(){
        var auth=SecurityContextHolder.getContext().getAuthentication();
        return auth!=null&&auth.isAuthenticated()&&auth.getPrincipal() instanceof Jwt&&CurrentUser.isAdmin();
    }
}
