package edu.cinema.auth;

import edu.cinema.checkin.config.JdbcCheckinUserProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

/** Uses three unmodified member5 source files in TEST scope, not a rewritten provider. */
@SpringBootTest
@ActiveProfiles("test")
class Member5AccountCompatibilityTest {
    @Autowired CheckerProvisioner provisioner;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    JdbcCheckinUserProvider member5;
    @BeforeEach void setup() {
        jdbc.update("DELETE FROM cinema_user");
        member5 = new JdbcCheckinUserProvider(jdbc);
    }
    @Test void provisionedCheckerUsesBcrypt12AndMember5ReadsSameIdentity() {
        assertThat(provisioner.provision("checker01", "CheckerTest123!")).isTrue();
        var account = users.find("checker01").orElseThrow();
        assertThat(account.passwordHash()).startsWith("$2a$12$").isNotEqualTo("CheckerTest123!");
        assertThat(member5.verifyPassword("checker01", "CheckerTest123!")).isTrue();
        assertThat(member5.verifyPassword("checker01", "WrongPassword!")).isFalse();
        var principal = member5.loadUser("checker01");
        assertThat(principal.id()).isEqualTo(account.id());
        assertThat(principal.roles()).containsExactly("CHECKER");
        assertThat(principal.permissions()).containsExactlyInAnyOrder("checkin:verify", "search:history");
    }
    @Test void bootstrapRepeatNeverResetsExistingPassword() {
        provisioner.provision("checker01", "OriginalPassword!");
        String hash = users.find("checker01").orElseThrow().passwordHash();
        assertThat(provisioner.provision("checker01", "DifferentPassword!")).isFalse();
        assertThat(users.find("checker01").orElseThrow().passwordHash()).isEqualTo(hash);
        assertThat(member5.verifyPassword("checker01", "OriginalPassword!")).isTrue();
        assertThat(member5.verifyPassword("checker01", "DifferentPassword!")).isFalse();
    }
    @Test void userCannotBeSilentlyPromotedToChecker() {
        users.create("viewer", passwords.encode("ViewerPass123!"), "USER");
        assertThatThrownBy(() -> provisioner.provision("viewer", "CheckerPass123!"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(users.find("viewer").orElseThrow().role()).isEqualTo("USER");
        assertThat(member5.loadUser("viewer").permissions()).isEmpty();
    }
    @Test void disabledCheckerIsNotReactivatedAndMember5RejectsIt() {
        provisioner.provision("checker01", "CheckerTest123!");
        jdbc.update("UPDATE cinema_user SET enabled=false WHERE username='checker01'");
        assertThatThrownBy(() -> provisioner.provision("checker01", "CheckerTest123!"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(member5.verifyPassword("checker01", "CheckerTest123!")).isFalse();
        assertThat(member5.loadUser("checker01")).isNull();
    }
    @Test void member5RecognizesAdminAndRejectsUnknownAccount() {
        users.create("admin", passwords.encode("AdminTest123!"), "ADMIN");
        assertThat(member5.verifyPassword("admin", "AdminTest123!")).isTrue();
        assertThat(member5.loadUser("admin").permissions()).contains("checkin:verify", "search:history");
        assertThat(member5.verifyPassword("missing", "AdminTest123!")).isFalse();
    }
    @ParameterizedTest
    @ValueSource(strings = {"", "short", "                                                                        "})
    void invalidPasswordCannotCreatePrivilegedAccount(String input) {
        assertThatThrownBy(() -> provisioner.provision("checker01", input)).isInstanceOf(IllegalArgumentException.class);
        assertThat(users.find("checker01")).isEmpty();
    }
    @Test void invalidUsernameCannotCreateAccount() {
        assertThatThrownBy(() -> provisioner.provision("bad\nname", "CheckerTest123!"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
