package edu.cinema.checkin.config;

import edu.cinema.checkin.model.CheckinUser;

/** 检票管理端账号来源。由成员2的用户表实现，密码校验留在 provider 内。 */
public interface CheckinUserProvider {

    boolean verifyPassword(String username, String rawPassword);

    CheckinUser loadUser(String username);
}
