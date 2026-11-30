package cn.jjq.cinema.schedule.integration;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.*;
import org.springframework.beans.factory.annotation.Value;

/** A Spring profile alone must never pretend that the separately built Maven dependency exists. */
@Component
public class Member2StartupGuard implements SmartInitializingSingleton {
    private final String mode;private final ObjectProvider<AdminIdentityPort> identity;
    public Member2StartupGuard(@Value("${cinema.security-mode:standalone}") String mode,ObjectProvider<AdminIdentityPort> identity){this.mode=mode;this.identity=identity;}
    @Override public void afterSingletonsInstantiated(){
        if("member2-compat".equals(mode)&&identity.getIfAvailable()==null)
            throw new IllegalStateException("成员2组件未安装或未按Maven member2-compat构建；拒绝启用安全兼容模式");
    }
}
