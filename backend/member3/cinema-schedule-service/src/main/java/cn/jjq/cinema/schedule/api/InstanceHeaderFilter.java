package cn.jjq.cinema.schedule.api;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

@Component
public class InstanceHeaderFilter extends OncePerRequestFilter {
    private final String instance;
    public InstanceHeaderFilter(@Value("${SCHEDULE_INSTANCE_ID:${HOSTNAME:local}}") String instance) { this.instance=instance; }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        response.setHeader("X-Schedule-Instance",instance);
        chain.doFilter(request,response);
    }
}
