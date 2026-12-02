package edu.cinema.checkin.service;

import edu.cinema.checkin.config.*;
import edu.cinema.checkin.model.CheckinUser;
import org.apache.shiro.authc.*;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.subject.Subject;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckinAuthenticationTest {
    @Test void ordinaryUserCannotLoginToCheckinRealm() {
        var provider=mock(CheckinUserProvider.class);
        when(provider.loadUser("viewer")).thenReturn(new CheckinUser(1L,"viewer",Set.of("USER"),Set.of()));
        when(provider.verifyPassword("viewer","correct-password")).thenReturn(true);
        var manager=new DefaultSecurityManager(new CheckinRealm(provider));
        try {
            var subject=new Subject.Builder(manager).buildSubject();
            assertThatThrownBy(()->subject.login(new UsernamePasswordToken("viewer","correct-password")))
                    .isInstanceOf(AuthenticationException.class);
        } finally { manager.destroy(); }
    }
    @Test void checkerHasPermissionsAndLogoutInvalidatesSubject() {
        var provider=mock(CheckinUserProvider.class);
        when(provider.loadUser("checker")).thenReturn(new CheckinUser(2L,"checker",Set.of("CHECKER"),Set.of("checkin:verify")));
        when(provider.verifyPassword("checker","correct-password")).thenReturn(true);
        var manager=new DefaultSecurityManager(new CheckinRealm(provider));
        try {
            var subject=new Subject.Builder(manager).buildSubject();
            subject.login(new UsernamePasswordToken("checker","correct-password"));
            assertThat(subject.isAuthenticated()).isTrue();assertThat(subject.isPermitted("checkin:verify")).isTrue();
            subject.logout();assertThat(subject.isAuthenticated()).isFalse();
        } finally { manager.destroy(); }
    }
}
