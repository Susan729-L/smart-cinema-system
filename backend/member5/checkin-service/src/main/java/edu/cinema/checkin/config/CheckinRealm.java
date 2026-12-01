package edu.cinema.checkin.config;

import edu.cinema.checkin.model.CheckinUser;
import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.IncorrectCredentialsException;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.UnknownAccountException;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.subject.PrincipalCollection;

/** Shiro Realm：只服务独立检票管理端，不参与主业务 API 的 Spring Security 链路。 */
public class CheckinRealm extends AuthorizingRealm {

    private final CheckinUserProvider userProvider;

    public CheckinRealm(CheckinUserProvider userProvider) {
        this.userProvider = userProvider;
        setName("checkinRealm");
    }

    @Override
    protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken token) throws AuthenticationException {
        UsernamePasswordToken upToken = (UsernamePasswordToken) token;
        String username = upToken.getUsername();
        CheckinUser user = userProvider.loadUser(username);
        if (user == null) {
            throw new UnknownAccountException("检票账号不存在");
        }
        if (!userProvider.verifyPassword(username, String.valueOf(upToken.getPassword()))) {
            throw new IncorrectCredentialsException("密码错误");
        }
        if (!user.roles().contains("CHECKER") && !user.roles().contains("ADMIN")) {
            throw new org.apache.shiro.authc.DisabledAccountException("Account has no check-in role");
        }
        // principal 中只放身份信息，不放密码
        return new SimpleAuthenticationInfo(user, upToken.getPassword(), getName());
    }

    @Override
    protected AuthorizationInfo doGetAuthorizationInfo(PrincipalCollection principals) {
        CheckinUser user = (CheckinUser) principals.getPrimaryPrincipal();
        SimpleAuthorizationInfo info = new SimpleAuthorizationInfo();
        info.setRoles(user.roles());
        info.setStringPermissions(user.permissions());
        return info;
    }
}
