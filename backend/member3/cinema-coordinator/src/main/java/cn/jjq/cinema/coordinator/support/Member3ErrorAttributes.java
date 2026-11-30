package cn.jjq.cinema.coordinator.support;

import org.springframework.boot.web.servlet.error.DefaultErrorAttributes;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.web.context.request.WebRequest;
import org.springframework.stereotype.Component;
import java.util.Map;

/** Keep Boot's existing fields, adding the member3 error contract without exposing exception details. */
@Component
public class Member3ErrorAttributes extends DefaultErrorAttributes {
    @Override public Map<String,Object> getErrorAttributes(WebRequest request,ErrorAttributeOptions options){
        Map<String,Object> out=super.getErrorAttributes(request,options.excluding(ErrorAttributeOptions.Include.MESSAGE,ErrorAttributeOptions.Include.STACK_TRACE,ErrorAttributeOptions.Include.EXCEPTION,ErrorAttributeOptions.Include.BINDING_ERRORS));
        int status=((Number)out.getOrDefault("status",500)).intValue();out.put("code",status);
        out.put("message",status==404?"接口不存在":"请求未能完成");
        Object trace=request.getAttribute(TraceContext.ATTRIBUTE,WebRequest.SCOPE_REQUEST);
        out.put("traceId",trace==null?TraceContext.current():String.valueOf(trace));return out;
    }
}
