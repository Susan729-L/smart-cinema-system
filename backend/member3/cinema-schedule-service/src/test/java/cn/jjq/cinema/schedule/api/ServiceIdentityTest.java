package cn.jjq.cinema.schedule.api;
import cn.jjq.cinema.schedule.support.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.MDC;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ServiceIdentityTest {
    final String order=UUID.randomUUID().toString(),checkin=UUID.randomUUID().toString(),job=UUID.randomUUID().toString(),legacy=UUID.randomUUID().toString();
    InternalAccessFilter scoped(boolean migration){return new InternalAccessFilter(legacy,false,"standalone",order,checkin,job,migration,new ObjectMapper());}
    int call(InternalAccessFilter filter,String method,String path,String credential)throws Exception{
        var req=new MockHttpServletRequest(method,path);if(credential!=null)req.addHeader("Authorization","Bearer "+credential);
        var res=new MockHttpServletResponse();filter.doFilter(req,res,(a,b)->{assertNotNull(a.getAttribute(InternalAccessFilter.AUTHORIZED_CALLER));((jakarta.servlet.http.HttpServletResponse)b).setStatus(204);});return res.getStatus();
    }
    @Test void orderIdentityOnlyReadsPhysicalSeatsAndShowtimes()throws Exception{
        assertEquals(204,call(scoped(false),"GET","/internal/showtimes/7",order));assertEquals(204,call(scoped(false),"GET","/internal/halls/1/seats",order));
        assertEquals(403,call(scoped(false),"POST","/internal/operations/operation-7/retry",order));
    }
    @Test void checkinIdentityCannotReadSeatsOrExecuteJobs()throws Exception{
        assertEquals(204,call(scoped(false),"GET","/internal/showtimes/7",checkin));assertEquals(403,call(scoped(false),"GET","/internal/halls/1/seats",checkin));assertEquals(403,call(scoped(false),"GET","/internal/cancellations/pending",checkin));
    }
    @Test void coordinatorIdentityOnlyAccessesCompensationRoutes()throws Exception{
        assertEquals(204,call(scoped(false),"GET","/internal/cancellations/pending",job));assertEquals(204,call(scoped(false),"GET","/internal/operations/operation-7",job));assertEquals(204,call(scoped(false),"POST","/internal/operations/operation-7/retry",job));assertEquals(403,call(scoped(false),"GET","/internal/showtimes/7",job));
    }
    @Test void missingWrongAndUserJwtAreRejected()throws Exception{
        assertEquals(401,call(scoped(false),"GET","/internal/showtimes/7",null));assertEquals(401,call(scoped(false),"GET","/internal/showtimes/7","invalid"));assertEquals(401,call(scoped(false),"GET","/internal/showtimes/7","header.payload.signature"));
    }
    @Test void legacyMigrationIsExplicitWhenScopedKeysExist()throws Exception{
        assertEquals(204,call(new InternalAccessFilter(legacy,false),"GET","/internal/showtimes/7",legacy));assertEquals(401,call(scoped(false),"GET","/internal/showtimes/7",legacy));assertEquals(204,call(scoped(true),"GET","/internal/showtimes/7",legacy));
    }
    @Test void groupModeCannotUseDevelopmentFlagToBypassInternalAuthentication()throws Exception{
        assertEquals(503,call(new InternalAccessFilter("",true,"member2-compat","","","",false,new ObjectMapper()),"GET","/internal/showtimes/7",null));
        assertEquals(204,call(new InternalAccessFilter("",true),"GET","/internal/showtimes/7",null));assertEquals(401,call(new InternalAccessFilter("",true),"GET","/internal/showtimes/7","invalid"));
    }
    @Test void duplicateWeakOrJwtShapedScopedKeysFailStartup(){
        assertThrows(IllegalArgumentException.class,()->new InternalAccessFilter("",false,"standalone",order,order,"",false,new ObjectMapper()));
        assertThrows(IllegalArgumentException.class,()->new InternalAccessFilter("",false,"standalone","weak","","",false,new ObjectMapper()));
        assertThrows(IllegalArgumentException.class,()->new InternalAccessFilter("",false,"standalone","header.payload.signature","","",false,new ObjectMapper()));
    }
    @Test void contextAndMatrixParametersCannotSkipAdminGuard()throws Exception{
        var req=new MockHttpServletRequest("GET","/cinema/api/admin;v=1/movies");req.setContextPath("/cinema");
        var res=new MockHttpServletResponse();new DevelopmentAccessFilter(false).doFilter(req,res,(a,b)->fail("unguarded admin"));assertEquals(503,res.getStatus());
    }
    @Test void standaloneCorsSupportsAllSixHeadersAndExposesOperationId()throws Exception{
        var filter=new Member3CorsConfiguration().member3Cors(new ObjectMapper(),"http://localhost:5173").getFilter();
        var req=new MockHttpServletRequest("OPTIONS","/api/admin/showtimes/1");req.addHeader("Origin","http://localhost:5173");req.addHeader("Access-Control-Request-Method","PUT");req.addHeader("Access-Control-Request-Headers","Authorization,Content-Type,Idempotency-Key,X-Trace-Id,X-Operation-Id,If-Match");
        var res=new MockHttpServletResponse();filter.doFilter(req,res,(a,b)->fail("preflight should complete"));assertEquals(200,res.getStatus());assertTrue(res.getHeader("Access-Control-Allow-Headers").contains("If-Match"));
        var actual=new MockHttpServletRequest("GET","/api/movies");actual.addHeader("Origin","http://localhost:5173");var out=new MockHttpServletResponse();filter.doFilter(actual,out,(a,b)->{});assertTrue(out.getHeader("Access-Control-Expose-Headers").contains("X-Operation-Id"));
    }
    @Test void invalidTraceIsReplacedAndContextRestoredEvenOnFailure()throws Exception{
        MDC.put("traceId","outer-context");try{
            var req=new MockHttpServletRequest("GET","/api/movies");req.addHeader("X-Trace-Id","bad trace!");var res=new MockHttpServletResponse();
            assertThrows(jakarta.servlet.ServletException.class,()->new RequestCorrelationFilter().doFilter(req,res,(a,b)->{assertTrue(TraceContext.valid(MDC.get("traceId")));assertNotEquals("outer-context",MDC.get("traceId"));throw new jakarta.servlet.ServletException("injected");}));
            assertTrue(TraceContext.valid(res.getHeader("X-Trace-Id")));assertEquals("outer-context",MDC.get("traceId"));
        }finally{MDC.clear();}
    }
}
