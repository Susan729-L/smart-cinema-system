package edu.cinema.checkin.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * 仅 dev/H2 演示使用：在成员2的 cinema_user 表中补一个 CHECKER 账号。
 * 真实环境请由管理员按成员2 schema 创建 CHECKER 账号，不要开启本 seeder。
 */
@Configuration
@Profile("dev")
public class CheckinUserSeeder {

    private static final Logger log = LoggerFactory.getLogger(CheckinUserSeeder.class);

    @Bean
    @ConditionalOnProperty(name = "cinema.checkin.seed-checker.enabled", havingValue = "true")
    CommandLineRunner seedChecker(JdbcTemplate jdbc,
                                  @Value("${cinema.checkin.seed-checker.username:checker01}") String username,
                                  @Value("${cinema.checkin.seed-checker.password:}") String password) {
        return args -> {
            if (password == null || password.isBlank()) {
                log.warn("checker.seed.skipped reason=empty_password");
                return;
            }
            Integer count = jdbc.queryForObject("select count(*) from cinema_user where username = ?", Integer.class, username);
            if (count != null && count > 0) {
                log.info("checker.seed.skipped reason=exists username={}", username);
                return;
            }
            jdbc.update("insert into cinema_user(username,password_hash,role_code,enabled) values(?,?,?,true)",
                    username, new BCryptPasswordEncoder(12).encode(password), "CHECKER");
            // 不记录密码本身
            log.info("checker.seed.created username={} role=CHECKER", username);
        };
    }
}
