package edu.cinema.order.service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** 业务编号生成：订单号/票券码/事件ID/token。 */
public final class OrderIds {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();

    private OrderIds() {
    }

    /** 订单号：O + 时间戳 + 随机后缀，唯一索引兜底。 */
    public static String orderNo() {
        return "O" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + random(8);
    }

    /** 票券码：T + 随机，ticket_code 唯一索引兜底。 */
    public static String ticketCode() {
        return "T" + random(16);
    }

    /** outbox 事件 ID：唯一，消息重试/重发共用同一 ID 保证幂等。 */
    public static String eventId(String prefix, String aggregateId) {
        return prefix + "-" + aggregateId;
    }

    /** 超时消息事件 ID：由订单号决定，重复投递不产生第二个事件。 */
    public static String timeoutEventId(String orderNo) {
        return eventId("OrderTimeoutCheck", orderNo);
    }

    public static String token() {
        return random(32);
    }

    private static String random(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
