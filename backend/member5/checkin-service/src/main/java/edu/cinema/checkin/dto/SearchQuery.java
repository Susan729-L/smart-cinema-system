package edu.cinema.checkin.dto;

/** 历史订单/检票检索条件。from + size 用于分页，上限在 Service 中限制。 */
public record SearchQuery(String keyword,
                          Long showtimeId,
                          Boolean checkedIn,
                          Integer from,
                          Integer size) {

    public int safeFrom() {
        return from == null || from < 0 ? 0 : from;
    }

    public int safeSize() {
        return size == null || size < 1 ? 20 : Math.min(size, 100);
    }
}
