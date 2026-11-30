package cn.jjq.cinema.coordinator.support;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
import org.slf4j.*;
import java.io.IOException;

/** Fallback for an independently built member3 app, not a copy of member2's TraceFilter. */
@Component @Order(Ordered.HIGHEST_PRECEDENCE+10)
public class RequestCorrelationFilter extends OncePerRequestFilter {
    private static final Logger log=LoggerFactory.getLogger(RequestCorrelationFilter.class);
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws IOException,ServletException{
        // member2's earlier filter has already established and owns this context.
        if(TraceContext.valid(MDC.get("traceId"))&&MDC.get("traceId").equals(res.getHeader(TraceContext.HEADER))){
            req.setAttribute(TraceContext.ATTRIBUTE,MDC.get("traceId"));chain.doFilter(req,res);return;
        }
        try(var scope=TraceContext.incoming(req.getHeader(TraceContext.HEADER))){
            req.setAttribute(TraceContext.ATTRIBUTE,TraceContext.current());res.setHeader(TraceContext.HEADER,TraceContext.current());
            try{chain.doFilter(req,res);}finally{log.info("http_request method={} status={}",req.getMethod(),res.getStatus());}
        }
    }
}
