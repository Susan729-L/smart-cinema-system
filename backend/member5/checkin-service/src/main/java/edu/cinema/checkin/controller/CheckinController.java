package edu.cinema.checkin.controller;

import edu.cinema.checkin.dto.CheckinRequest;
import edu.cinema.checkin.dto.CheckinResult;
import edu.cinema.checkin.dto.SearchQuery;
import edu.cinema.checkin.dto.SearchResponse;
import edu.cinema.checkin.model.CheckinUser;
import edu.cinema.checkin.service.CheckinService;
import edu.cinema.checkin.service.SearchService;
import jakarta.validation.Valid;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.authz.UnauthorizedException;
import org.apache.shiro.subject.Subject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 独立检票管理端接口：由 Shiro 保护，路径前缀与设计方案 7.1 节一致。
 */
@RestController
@RequestMapping("/ticket-admin/api")
public class CheckinController {

    private final CheckinService checkinService;
    private final SearchService searchService;

    public CheckinController(CheckinService checkinService, SearchService searchService) {
        this.checkinService = checkinService;
        this.searchService = searchService;
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestParam String username, @RequestParam String password) {
        Subject subject = SecurityUtils.getSubject();
        // A new login must check the submitted credentials, never return a cached old identity.
        subject.logout();
        UsernamePasswordToken token = new UsernamePasswordToken(username, password);
        try { subject.login(token); }
        finally { token.clear(); }
        CheckinUser user = (CheckinUser) subject.getPrincipal();
        return Map.of("authenticated", true,
                "username", user.username(),
                "roles", user.roles(),
                "permissions", user.permissions());
    }

    @PostMapping("/logout")
    public Map<String, Boolean> logout() {
        SecurityUtils.getSubject().logout();
        return Map.of("authenticated", false);
    }

    @GetMapping("/denied")
    public Map<String, String> denied() {
        return Map.of("status", "FORBIDDEN", "message", "当前账号没有检票或检索权限");
    }

    /** 一次性核销：成功只有一次，重复提交返回 ALREADY_CHECKED_IN。 */
    @PostMapping("/checkin")
    public CheckinResult checkin(@Valid @RequestBody CheckinRequest request) {
        CheckinUser user = currentUser();
        // 过滤器已拦截，这里再做一次显式校验，防止路径配置变更导致越权
        SecurityUtils.getSubject().checkPermission("checkin:verify");
        return checkinService.checkIn(request, user.id(), user.username());
    }

    /** 管理端历史检索：以 ES 为准，允许短暂延迟。 */
    @GetMapping("/search")
    public SearchResponse search(@ModelAttribute SearchQuery query) {
        currentUser();
        SecurityUtils.getSubject().checkPermission("search:history");
        return searchService.search(query);
    }

    private CheckinUser currentUser() {
        Object principal = SecurityUtils.getSubject().getPrincipal();
        if (!(principal instanceof CheckinUser user)) {
            throw new UnauthorizedException("请先登录检票管理端");
        }
        return user;
    }
}
