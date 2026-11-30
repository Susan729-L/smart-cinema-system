package cn.jjq.cinema.schedule.member2compat;

import cn.jjq.cinema.schedule.api.InternalAccessFilter;
import edu.cinema.security.InternalServiceAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Only trusts the enum attribute set AFTER member3's pre-security filter validates scope. */
@Component
@ConditionalOnProperty(name="cinema.security-mode",havingValue="member2-compat")
public class Member2InternalServiceAccess implements InternalServiceAccess {
    @Override public boolean isAuthorized(HttpServletRequest request) {
        Object caller = request.getAttribute(InternalAccessFilter.AUTHORIZED_CALLER);
        return caller == InternalAccessFilter.Caller.ORDERS
                || caller == InternalAccessFilter.Caller.CHECKIN
                || caller == InternalAccessFilter.Caller.COORDINATOR;
        // LEGACY and ISOLATED_DEMO are deliberately NOT accepted in integrated mode.
    }
}
