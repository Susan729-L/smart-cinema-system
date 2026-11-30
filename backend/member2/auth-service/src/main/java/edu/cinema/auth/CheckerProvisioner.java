package edu.cinema.auth;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;

/** Explicit administrator-side provisioning only; never exposed through a public controller. */
@Service
public class CheckerProvisioner {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    public CheckerProvisioner(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }
    public boolean provision(String username, String password) {
        if (username == null || !username.matches("[A-Za-z0-9_]{3,32}"))
            throw new IllegalArgumentException("Invalid CHECKER username: use 3-32 ASCII letters, digits or underscores");
        if (password == null || password.isBlank() || password.length() < 8 || password.length() > 64
                || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalArgumentException("Invalid CHECKER password: require 8-64 characters and at most 72 UTF-8 bytes");
        var existing = users.find(username);
        if (existing.isPresent()) {
            requireEnabledChecker(existing.get());
            return false; // Do not reset a password or upgrade an existing account.
        }
        try {
            users.create(username, passwords.encode(password), "CHECKER");
            return true;
        } catch (DuplicateKeyException ex) {
            // A second auth replica may have provisioned the same username first.
            var winner = users.find(username).orElseThrow(() -> new IllegalStateException("CHECKER provisioning conflict"));
            requireEnabledChecker(winner);
            return false;
        }
    }
    private static void requireEnabledChecker(UserRepository.Account account) {
        if (!account.role().equals("CHECKER") || !account.enabled())
            throw new IllegalStateException("CHECKER username already belongs to another role or a disabled account; no changes made");
    }
}
