package edu.cinema.checkin.dto;

import java.time.LocalDateTime;

/**
 * status 取值：SUCCESS / ALREADY_CHECKED_IN / INVALID_TICKET / ORDER_NOT_PAID /
 *             WRONG_SHOWTIME / ERROR
 * 业务失败返回 HTTP 200 + status，便于前端统一展示提示；系统异常返回 5xx。
 */
public record CheckinResult(String status,
                            String message,
                            String ticketCode,
                            String checkinNo,
                            LocalDateTime checkedAt) {

    public static CheckinResult of(String status, String message, String ticketCode) {
        return new CheckinResult(status, message, ticketCode, null, null);
    }
}
