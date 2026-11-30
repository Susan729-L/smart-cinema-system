package edu.cinema.checkin.controller;

import edu.cinema.checkin.dto.SearchQuery;
import edu.cinema.checkin.dto.SearchResponse;
import edu.cinema.checkin.service.SearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部检索端点。故意不使用 /api/search/orders：
 * 成员2的主业务 Spring Security  FilterChain 已声明该路径属于主业务 API（USER/ADMIN），
 * 且对 /ticket-admin/** denyAll。检票服务只暴露 /ticket-admin/** 给检票员，
 * 另以 /internal/** 供主业务服务在集群内部调用；禁止对公网暴露。
 */
@RestController
@RequestMapping("/internal")
public class InternalSearchController {

    private final SearchService searchService;

    public InternalSearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/search/orders")
    public SearchResponse searchOrders(@ModelAttribute SearchQuery query) {
        return searchService.search(query);
    }
}
