package edu.cinema.auth;

import edu.cinema.security.CinemaSecurityAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

/** Peer order service runs its service-layer tests with WebEnvironment.NONE. */
class NonWebSecurityAutoConfigurationTest {
    @Test void servletSecurityDoesNotRequireHttpSecurityInNonWebContexts() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(CinemaSecurityAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(CinemaSecurityAutoConfiguration.class);
                    assertThat(context).doesNotHaveBean("cinemaInternalServiceChain");
                    assertThat(context).doesNotHaveBean("cinemaSecurityFilterChain");
                });
    }
}
