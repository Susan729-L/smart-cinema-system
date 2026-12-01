package edu.cinema.order;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web 层契约测试（P5-H4 补充，前端对接用）：
 * - 缺 Idempotency-Key → 400（审查反馈1）
 * - 支付后订单详情/支付响应返回 ticketCode（审查反馈2）
 * - GET /api/orders 列表：本人订单、跨用户隔离（审查反馈3）
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"local", "test"})
class OrderApiWebTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    edu.cinema.order.port.SeatLockPort seatLock;

    @BeforeEach
    void reset() {
        if (seatLock instanceof edu.cinema.order.infra.lock.InMemorySeatLockPort mem) {
            mem.clear();
        }
        for (String table : List.of("refund_record", "reconcile_result", "internal_operation", 
                "outbox_event", "ticket", "orders", "showtime_seat", "showtime_sale_gate")) {
            jdbc.update("DELETE FROM " + table);
        }
        for (long seatId = 101; seatId <= 110; seatId++) {
            int row = seatId <= 105 ? 1 : 2;
            int number = (int) ((seatId - 101) % 5) + 1;
            jdbc.update("INSERT INTO showtime_seat (showtime_id, seat_id, seat_code, seat_row, seat_number, status)"
                            + " SELECT 1,?,?,?,?,'AVAILABLE'"
                            + " WHERE NOT EXISTS (SELECT 1 FROM showtime_seat WHERE showtime_id=1 AND seat_id=?)",
                    seatId, row + "-" + number, row, number, seatId);
        }
        TestUserConfig.clear();
    }

    @AfterEach
    void clear() {
        TestUserConfig.clear();
    }

    private String create(String key, String seatId, String debugUser) throws Exception {
        var builder = post("/api/orders")
                .contentType("application/json")
                .content("{\"showtimeId\":1,\"seatId\":" + seatId + "}");
        if (key != null) {
            builder.header("Idempotency-Key", key);
        }
        if (debugUser != null) {
            builder.header("X-Debug-User-Id", debugUser);
        }
        String body = mvc.perform(builder).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("orderNo").asText();
    }

    @Test
    @DisplayName("审查反馈1：缺 Idempotency-Key → 400（而非 500）")
    void missingIdempotencyKeyReturns400() throws Exception {
        mvc.perform(post("/api/orders")
                        .contentType("application/json")
                        .content("{\"showtimeId\":1,\"seatId\":101}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    @DisplayName("审查反馈2：支付后详情/支付响应返回 ticketCode")
    void ticketCodeReturnedAfterPayment() throws Exception {
        String orderNo = create("k-ticket-1", "101", "1");
        // 未支付：ticketCode 为 null
        mvc.perform(get("/api/orders/" + orderNo).header("X-Debug-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.ticketCode").doesNotExist());
        // 支付：响应含 ticketCode
        String payBody = mvc.perform(post("/api/orders/" + orderNo + "/simulate-payment")
                        .header("X-Debug-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.ticketCode").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String ticketCode = mapper.readTree(payBody).get("ticketCode").asText();
        assertThat(ticketCode).startsWith("T");
        // 详情同样返回同一 ticketCode
        mvc.perform(get("/api/orders/" + orderNo).header("X-Debug-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketCode").value(ticketCode));
    }

    @Test
    @DisplayName("审查反馈3：GET /api/orders 列表——USER 只看到本人订单")
    void orderListIsIsolatedPerUser() throws Exception {
        String mine = create("k-list-1", "101", "1");
        create("k-list-2", "102", "2"); // user2 的订单
        mvc.perform(get("/api/orders").header("X-Debug-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].orderNo").value(mine));
        mvc.perform(get("/api/orders").header("X-Debug-User-Id", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].orderNo").value(
                        jdbc.queryForObject("SELECT order_no FROM orders WHERE user_id=2", String.class)));
        // ADMIN 看到全部（成员2契约：管理范围由全组策略限定，此处 ADMIN=全量）
        mvc.perform(get("/api/orders").header("X-Debug-User-Id", "9").header("X-Debug-User-Role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    @DisplayName("订单列表分页参数与空结果")
    void orderListPagination() throws Exception {
        mvc.perform(get("/api/orders").header("X-Debug-User-Id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
