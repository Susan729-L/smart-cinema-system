package cn.jjq.cinema.schedule.integration;

import org.springframework.boot.autoconfigure.AutoConfigurationImportFilter;
import org.springframework.boot.autoconfigure.AutoConfigurationMetadata;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import java.util.Set;

/** Maven adds real components only in the optional build; runtime opt-in is a separate decision. */
public class Member2SecurityImportGate implements AutoConfigurationImportFilter,EnvironmentAware {
    private Environment environment;
    private static final Set<String> SECURITY=Set.of("edu.cinema.security.CinemaSecurityAutoConfiguration",
            "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration",
            "org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration",
            "org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration",
            "org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration",
            "org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration");
    @Override public void setEnvironment(Environment environment){this.environment=environment;}
    @Override public boolean[] match(String[] classes,AutoConfigurationMetadata metadata){
        boolean enabled="member2-compat".equals(environment.getProperty("cinema.security-mode","standalone"));
        boolean[] result=new boolean[classes.length];
        for(int i=0;i<classes.length;i++)result[i]=enabled||!SECURITY.contains(classes[i]==null?"":classes[i]);
        return result;
    }
}
