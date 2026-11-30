package edu.cinema.checkin.model;

import java.util.Set;

/**
 * Shiro 独立检票管理端的登录主体。密码不进入 principal，仅保留身份、角色与权限。
 */
public record CheckinUser(Long id,
                          String username,
                          Set<String> roles,
                          Set<String> permissions) {
}
