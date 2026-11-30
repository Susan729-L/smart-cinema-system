package edu.cinema.auth;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.*;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
@Profile("dev")
public class DevAccounts {
    @Bean
    CommandLineRunner demoAccounts(UserRepository users, PasswordEncoder passwords) {
        return args -> {
            for (String[] account : new String[][] {{"viewer","USER"},{"otheruser","USER"},{"admin","ADMIN"},{"checker01","CHECKER"}}) {
                if(users.find(account[0]).isEmpty()) users.create(account[0],passwords.encode("CinemaDemo123!"),account[1]);
            }
        };
    }
}
