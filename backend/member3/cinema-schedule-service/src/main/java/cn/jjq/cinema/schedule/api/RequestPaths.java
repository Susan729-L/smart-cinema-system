package cn.jjq.cinema.schedule.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UrlPathHelper;

final class RequestPaths {
    private static final UrlPathHelper HELPER=new UrlPathHelper();
    private RequestPaths() { }
    static String applicationPath(HttpServletRequest request){
        String path=request.getServletPath();
        if(path==null||path.isEmpty())path=HELPER.getPathWithinApplication(request);
        return StringUtils.cleanPath(HELPER.removeSemicolonContent(path));
    }
}
