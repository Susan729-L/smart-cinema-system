package edu.cinema.checkin.service;

import edu.cinema.checkin.dto.CheckinRequest;
import edu.cinema.checkin.dto.CheckinResult;
import edu.cinema.checkin.metrics.CheckinMetrics;
import edu.cinema.checkin.model.CheckinRecord;
import edu.cinema.checkin.model.OutboxEvent;
import edu.cinema.checkin.repository.CheckinRecordRepository;
import edu.cinema.checkin.repository.OutboxEventRepository;
import edu.cinema.checkin.repository.TicketRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 一次性核销核心逻辑。
 *
 * 并发安全依赖三层：
 *   1) ticket 表的 conditional UPDATE ... WHERE checked_in = 0（原子闸门）；
 *   2) checkin_record.ticket_id 唯一索引（第二道防线）；
 *   3) 事务：UPDATE + INSERT 流水 + INSERT outbox 同生共死。
 * 注意：ES 只用于检索，绝不参与核销资格判断。
 */
@Service
public class CheckinService {

    private static final Logger log = LoggerFactory.getLogger(CheckinService.class);
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final TicketRepository ticketRepository;
    private final CheckinRecordRepository checkinRecordRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final CheckinMetrics metrics;
    private final CheckinEligibilityGuard eligibility;

    public CheckinService(TicketRepository ticketRepository,
                          CheckinRecordRepository checkinRecordRepository,
                          OutboxEventRepository outboxEventRepository,
                          ObjectMapper objectMapper,
                          CheckinMetrics metrics, CheckinEligibilityGuard eligibility) {
        this.ticketRepository = ticketRepository;
        this.checkinRecordRepository = checkinRecordRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.metrics = metrics; this.eligibility = eligibility;
    }

    @Transactional
    public CheckinResult checkIn(CheckinRequest request, Long operatorId, String operatorName) {
        long started = metrics.start();
        String resultCode = "ERROR";
        try {
            CheckinResult result = doCheckIn(request, operatorId, operatorName);
            resultCode = result.status();
            return result;
        } finally {
            metrics.record(resultCode, started);
        }
    }

    private CheckinResult doCheckIn(CheckinRequest request, Long operatorId, String operatorName) {
        String code = request.ticketCode() == null ? "" : request.ticketCode().trim();
        TicketRepository.TicketView view = ticketRepository.findViewByTicketCode(code).orElse(null);
        if (view == null) {
            return CheckinResult.of("INVALID_TICKET", "票券不存在或订单记录缺失", code);
        }
        if ("REFUNDED".equalsIgnoreCase(String.valueOf(view.getOrderStatus()))) {
            return CheckinResult.of("TICKET_VOIDED", "订单已退款，原票券已作废", code);
        }
        if (!"PAID".equalsIgnoreCase(String.valueOf(view.getOrderStatus()))) {
            return CheckinResult.of("ORDER_NOT_PAID", "订单未支付，不能检票", code);
        }
        if (request.showtimeId() != null && !request.showtimeId().equals(view.getShowtimeId())) {
            return CheckinResult.of("WRONG_SHOWTIME", "票券与当前场次不一致", code);
        }

        LocalDateTime now = LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"));
        String rejection = eligibility.reject(view.getShowtimeId(),view.getOrderNo(),view.getId(),now);
        if(rejection != null) return CheckinResult.of(rejection, "票券、场次或检票时间校验未通过", code);
        int updated = ticketRepository.checkIn(view.getId(), now, operatorId);
        if (updated == 0) {
            // 条件更新失败：只允许解释为"已被核销"（资格校验已在上面完成）
            return CheckinResult.of("ALREADY_CHECKED_IN", "该票券已核销，请勿重复使用", code);
        }

        String checkinNo = "CK" + now.format(NO_FMT) + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        checkinRecordRepository.save(new CheckinRecord(
                view.getId(), view.getTicketCode(), view.getOrderNo(), view.getShowtimeId(),
                operatorId, operatorName, checkinNo, now));

        outboxEventRepository.save(buildEvent(view, checkinNo, now, operatorName));

        log.info("checkin.success ticketCode={} orderNo={} checkinNo={} operator={} traceId={}",
                view.getTicketCode(), view.getOrderNo(), checkinNo, operatorName, traceId());
        return new CheckinResult("SUCCESS", "检票成功", view.getTicketCode(), checkinNo, now);
    }

    private OutboxEvent buildEvent(TicketRepository.TicketView view, String checkinNo,
                                   LocalDateTime now, String operatorName) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ticketId", view.getId());
        payload.put("ticketCode", view.getTicketCode());
        payload.put("orderNo", view.getOrderNo());
        payload.put("showtimeId", view.getShowtimeId());
        payload.put("checkedIn", true);
        payload.put("checkedAt", now.toString());
        payload.put("checkinNo", checkinNo);
        payload.put("operatorName", operatorName);
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("序列化 TicketCheckedIn 事件失败", e);
        }
        return new OutboxEvent(UUID.randomUUID().toString(),
                "ticket:" + view.getId(), "TICKET_CHECKED_IN", json);
    }

    private String traceId() {
        return org.slf4j.MDC.get("traceId");
    }
}
