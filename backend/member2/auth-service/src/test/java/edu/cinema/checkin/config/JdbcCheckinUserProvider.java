package edu.cinema.checkin.config;

import edu.cinema.checkin.model.CheckinUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 对齐成员2的 cinema_user 表：id, username, password_hash, role_code, enabled。
 * role_code 取值来自成员2 schema：USER / ADMIN / CHECKER。
 * 这里只使用 spring-security-crypto 的 BCrypt 工具类，不依赖成员2的 cinema-security 自动配置。
 */
@Component
public class JdbcCheckinUserProvider implements CheckinUserProvider {

    private static final String SQL_ACCOUNT =
            "select id, username, password_hash, role_code, enabled from cinema_user where username = ?";

    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

    public JdbcCheckinUserProvider(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean verifyPassword(String username, String rawPassword) {
        Account account = findAccount(username);
        return account != null && account.enabled()
                && rawPassword != null && encoder.matches(rawPassword, account.passwordHash());
    }

    @Override
    public CheckinUser loadUser(String username) {
        Account account = findAccount(username);
        if (account == null || !account.enabled()) {
            return null;
        }
        Set<String> roles = new HashSet<>();
        roles.add(account.roleCode());
        return new CheckinUser(account.id(), account.username(), roles, permissionsOf(roles));
    }

    private Account findAccount(String username) {
        List<Account> rows = jdbc.query(SQL_ACCOUNT,
                (rs, n) -> new Account(rs.getLong("id"), rs.getString("username"),
                        rs.getString("password_hash"), rs.getString("role_code"), rs.getBoolean("enabled")),
                username);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 最小权限：只有 CHECKER / ADMIN 能检票；USER 不能被提升为检票员。 */
    private static Set<String> permissionsOf(Set<String> roles) {
        Set<String> permissions = new HashSet<>();
        if (roles.contains("ADMIN")) {
            permissions.add("checkin:verify");
            permissions.add("search:history");
            permissions.add("metrics:read");
        }
        if (roles.contains("CHECKER")) {
            permissions.add("checkin:verify");
            permissions.add("search:history");
        }
        return permissions;
    }

    private record Account(Long id, String username, String passwordHash, String roleCode, boolean enabled) {
    }
}
