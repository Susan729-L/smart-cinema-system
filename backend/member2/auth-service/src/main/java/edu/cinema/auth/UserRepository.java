package edu.cinema.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public class UserRepository {
    public record Account(long id, String username, String passwordHash, String role, boolean enabled) { }
    private final JdbcTemplate jdbc;
    public UserRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public Optional<Account> find(String username) {
        return jdbc.query("SELECT id, username, password_hash, role_code, enabled FROM cinema_user WHERE username = ?",
                (rs, row) -> new Account(rs.getLong("id"), rs.getString("username"), rs.getString("password_hash"),
                        rs.getString("role_code"), rs.getBoolean("enabled")), username).stream().findFirst();
    }
    public void create(String username, String hash, String role) {
        jdbc.update("INSERT INTO cinema_user(username,password_hash,role_code,enabled) VALUES(?,?,?,true)", username, hash, role);
    }
}
