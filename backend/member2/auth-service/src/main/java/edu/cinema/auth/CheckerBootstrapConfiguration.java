package edu.cinema.auth;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

@Configuration
@ConditionalOnProperty(name = "cinema.accounts.checker-bootstrap.enabled", havingValue = "true")
public class CheckerBootstrapConfiguration {
    @Bean
    CommandLineRunner provisionSharedChecker(CheckerProvisioner provisioner, Environment environment,
            @Value("${cinema.accounts.checker-bootstrap.username:checker01}") String username,
            @Value("${cinema.accounts.checker-bootstrap.password:}") String password) {
        return args -> {
            if (environment.acceptsProfiles(Profiles.of("dev")))
                throw new IllegalStateException("Use shared-database CHECKER bootstrap without the dev profile");
            boolean created = provisioner.provision(username, password);
            LoggerFactory.getLogger(CheckerBootstrapConfiguration.class)
                    .info("checker_bootstrap result={} role=CHECKER", created ? "CREATED" : "EXISTS_UNCHANGED");
        };
    }
}
