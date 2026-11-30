package cn.jjq.cinema.coordinator.support;

import org.slf4j.MDC;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import java.util.Map;
import java.util.UUID;

/** Member3 standalone context; optional member2 TraceFilter remains authoritative when installed. */
public final class TraceContext {
    public static final String HEADER="X-Trace-Id";
    public static final String ATTRIBUTE="member3.traceId";
    private TraceContext() { }
    public static boolean valid(String value){return value!=null&&value.matches("[A-Za-z0-9_-]{1,64}");}
    public static String current(){String value=MDC.get("traceId");return valid(value)?value:"unassigned";}
    public static String outgoing(){String value=MDC.get("traceId");return valid(value)?value:UUID.randomUUID().toString();}
    public static Scope incoming(String trace){return new Scope(valid(trace)?trace:UUID.randomUUID().toString(),null,null,true);}
    public static Scope task(String requestId){return new Scope(UUID.randomUUID().toString(),"requestId",requestId,true);}
    public static Scope tag(String key,String value){return new Scope(outgoing(),key,value,false);}
    public static ClientHttpRequestInterceptor propagation(){return (request,body,execution)->{
        request.getHeaders().set(HEADER,outgoing());return execution.execute(request,body);
    };}
    public static final class Scope implements AutoCloseable {
        private final Map<String,String> previous=MDC.getCopyOfContextMap();
        private Scope(String trace,String key,String value,boolean clear){
            if(clear)MDC.clear();MDC.put("traceId",trace);if(key!=null&&value!=null)MDC.put(key,value);
        }
        @Override public void close(){MDC.clear();if(previous!=null)MDC.setContextMap(previous);}
    }
}
