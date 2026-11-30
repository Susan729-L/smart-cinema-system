package edu.cinema.checkin.service;

import edu.cinema.checkin.dto.CheckinRequest;
import edu.cinema.checkin.dto.CheckinResult;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 真实外部依赖端到端用例：默认禁用，不会在 CI/无环境时假通过。
 * 启用条件：真实 MySQL + ES + RabbitMQ 已就绪，且存在 PAID 票券 TKT-E2E-0001。
 * 启用方式：删除 @Disabled，并设置 DB_URL / ES_BASE_URL / RABBITMQ 地址后运行。
 */
@Disabled("需要真实 MySQL/ES/RabbitMQ 与预置 PAID 票券；本地单元测试不覆盖")
@SpringBootTest
@ActiveProfiles("test")
class ExternalBusinessTest {

    @Autowired
    private CheckinService checkinService;

    @Test
    void realTicketCanBeCheckedInOnlyOnce() {
        CheckinRequest request = new CheckinRequest("TKT-E2E-0001", 9L, "e2e-idempotency-1");
        CheckinResult first = checkinService.checkIn(request, 99L, "e2e-checker");
        CheckinResult second = checkinService.checkIn(request, 99L, "e2e-checker");
        assertEquals("SUCCESS", first.status());
        assertEquals("ALREADY_CHECKED_IN", second.status());
    }
}
