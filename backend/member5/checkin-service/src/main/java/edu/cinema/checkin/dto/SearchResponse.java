package edu.cinema.checkin.dto;

import java.util.List;
import java.util.Map;

/**
 * indexMayLag=true 提醒前端：ES 是最终一致性索引，核销资格必须回 MySQL 主库核验。
 */
public record SearchResponse(long total,
                             List<Map<String, Object>> hits,
                             long tookMillis,
                             boolean indexMayLag) {
}
