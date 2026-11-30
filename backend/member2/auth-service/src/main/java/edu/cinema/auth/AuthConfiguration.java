package edu.cinema.auth;

import edu.cinema.security.CinemaSecurityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;

@Configuration
public class AuthConfiguration {
    @Bean
    AuthenticationManager loginAuthenticationManager(UserRepository users, PasswordEncoder passwords) {
        UserDetailsService details = username -> {
            var account = users.find(username).orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
            return User.withUsername(account.username()).password(account.passwordHash())
                    .roles(account.role()).disabled(!account.enabled()).build();
        };
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(details);
        provider.setPasswordEncoder(passwords);
        return new ProviderManager(provider);
    }
    @Bean
    JwtEncoder loginJwtEncoder(CinemaSecurityProperties p) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(p.jwtSecret().getBytes(StandardCharsets.UTF_8)));
    }
}
