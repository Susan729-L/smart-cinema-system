package cn.jjq.cinema.schedule.api;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import cn.jjq.cinema.schedule.integration.AdminIdentityPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import java.util.function.Supplier;

/** Closed until explicit isolated development mode; replace with the group's Security integration. */
@Component
@Order(Ordered.LOWEST_PRECEDENCE-10)
public class DevelopmentAccessFilter extends OncePerRequestFilter {
    private final boolean development;
    private final String mode;
    private final Supplier<AdminIdentityPort> identity;
    public DevelopmentAccessFilter(boolean development){this(development,"standalone",()->null);}
    @Autowired public DevelopmentAccessFilter(@Value("${cinema.admin-development-enabled:false}") boolean development,
            @Value("${cinema.security-mode:standalone}") String mode,ObjectProvider<AdminIdentityPort> identity){
        this(development,mode,identity::getIfAvailable);
    }
    private DevelopmentAccessFilter(boolean development,String mode,Supplier<AdminIdentityPort> identity){
        if(!java.util.List.of("standalone","member2-compat").contains(mode))throw new IllegalArgumentException("未知成员3安全模式");
        this.development=development;this.mode=mode;this.identity=identity;
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String path=RequestPaths.applicationPath(request);
        if(path.equals("/api/admin")||path.startsWith("/api/admin/")){
            AdminIdentityPort real=identity.get();
            if("member2-compat".equals(mode)&&real!=null&&real.isAuthenticatedAdmin()){chain.doFilter(request,response);return;}
            if("standalone".equals(mode)&&development){chain.doFilter(request,response);return;}
            response.setStatus("member2-compat".equals(mode)&&real!=null?403:503);
            response.setContentType("application/json;charset=UTF-8");
            new com.fasterxml.jackson.databind.ObjectMapper().writeValue(response.getWriter(),new Models.ApiError(response.getStatus(),
                    response.getStatus()==403?"需要真实ADMIN身份":"管理接口未接入认证；仅隔离开发模式可启用"));
            return;
        }
        chain.doFilter(request,response);
    }
}
