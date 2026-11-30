package cn.jjq.cinema.schedule.api;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.beans.factory.annotation.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Opaque service credentials, separate from all user/ADMIN JWTs. No credentials are logged. */
@Component @Order(Ordered.HIGHEST_PRECEDENCE+30)
public class InternalAccessFilter extends OncePerRequestFilter {
    public static final String AUTHORIZED_CALLER="member3.validatedInternalCaller";
    public enum Caller { ORDERS,CHECKIN,COORDINATOR,LEGACY,ISOLATED_DEMO }
    private final String legacy;
    private final EnumMap<Caller,String> scoped=new EnumMap<>(Caller.class);
    private final boolean development,acceptLegacy;
    private final ObjectMapper json;
    @Autowired public InternalAccessFilter(@Value("${SCHEDULE_SERVICE_BEARER_TOKEN:}") String legacy,
            @Value("${cinema.admin-development-enabled:false}") boolean development,
            @Value("${cinema.security-mode:standalone}") String mode,
            @Value("${SCHEDULE_ORDER_BEARER_TOKEN:}") String order,
            @Value("${SCHEDULE_CHECKIN_BEARER_TOKEN:}") String checkin,
            @Value("${SCHEDULE_COORDINATOR_BEARER_TOKEN:}") String coordinator,
            @Value("${SCHEDULE_ALLOW_LEGACY_WITH_SCOPED:false}") boolean migration,ObjectMapper json){
        this.legacy=legacy;this.development=development&&"standalone".equals(mode);this.json=json;
        add(Caller.ORDERS,order);add(Caller.CHECKIN,checkin);add(Caller.COORDINATOR,coordinator);
        if(jwtShape(legacy))throw new IllegalArgumentException("服务凭据不能使用用户JWT");
        acceptLegacy=scoped.isEmpty()||migration;
    }
    public InternalAccessFilter(String token,boolean development){this(token,development,"standalone","","","",false,new ObjectMapper());}
    private static boolean jwtShape(String token){return token!=null&&token.matches("[^.]+\\.[^.]+\\.[^.]+");}
    private void add(Caller role,String token){
        if(token.isBlank())return;
        if(token.length()<32||jwtShape(token)||scoped.containsValue(token))
            throw new IllegalArgumentException("分调用方凭据须为不同的至少32字符随机值，且不能使用JWT");
        scoped.put(role,token);
    }
    private boolean same(String expected,String candidate){return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),candidate.getBytes(StandardCharsets.UTF_8));}
    private Caller authenticate(String header){
        if(header==null||header.length()<7||!header.regionMatches(true,0,"Bearer ",0,7))return null;
        String value=header.substring(7);
        for(var entry:scoped.entrySet())if(same(entry.getValue(),value))return entry.getKey();
        if(acceptLegacy&&!legacy.isBlank()&&same(legacy,value))return Caller.LEGACY;
        return null;
    }
    private boolean allowed(Caller caller,String method,String path){
        if(caller==Caller.LEGACY||caller==Caller.ISOLATED_DEMO)return true;
        boolean showtime=path.matches("/internal/showtimes/[^/]+");
        if(caller==Caller.CHECKIN)return "GET".equals(method)&&showtime;
        if(caller==Caller.ORDERS)return "GET".equals(method)&&(showtime||path.matches("/internal/halls/[^/]+/seats"));
        // Authorize route families, then let controller/service validation report malformed IDs as 400.
        return ("GET".equals(method)&&(path.equals("/internal/cancellations/pending")||path.matches("/internal/operations/[^/]+")))
                ||("POST".equals(method)&&path.matches("/internal/operations/[^/]+/retry"));
    }
    private void deny(HttpServletResponse response,int status,String message)throws IOException{
        response.setStatus(status);response.setContentType("application/json;charset=UTF-8");
        json.writeValue(response.getWriter(),new Models.ApiError(status,message));
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws IOException,ServletException{
        String path=RequestPaths.applicationPath(request);
        if(path.equals("/internal")||path.startsWith("/internal/")){
            String header=request.getHeader("Authorization");Caller caller=authenticate(header);
            boolean configured=!scoped.isEmpty()||!legacy.isBlank();
            if(!configured&&development&&(header==null||header.isBlank()))caller=Caller.ISOLATED_DEMO;
            if(caller==null){deny(response,!configured&&(header==null||header.isBlank())?503:401,"服务间身份未配置或无效");return;}
            if(!allowed(caller,request.getMethod(),path)){deny(response,403,"服务凭据无权调用此接口");return;}
            request.setAttribute(AUTHORIZED_CALLER,caller);
        }
        chain.doFilter(request,response);
    }
}
