package edu.cinema.order.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * 成员3 内部动作支撑表仓储：
 * showtime_sale_gate（冻结销售门，新订单必须经过）、
 * internal_operation（operationId 幂等回执）、reconcile_result（对账请求去重）。
 */
@Repository
public class ShowtimeActionRepository {

    private final JdbcTemplate jdbc;

    public ShowtimeActionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record OperationRow(String operationId, String action, long showtimeId, int version,
                               String status, String resultJson) {
    }

    // ---- 冻结销售门（独立数据库方案：订单服务自身事务冻结/恢复，新订单必须经过） ----

    public boolean isFrozen(long showtimeId) {
        // 与冻结/恢复销售使用同一行锁，持有至创建/支付事务提交。
        jdbc.update("INSERT INTO showtime_sale_gate(showtime_id,frozen) VALUES (?,false) ON DUPLICATE KEY UPDATE showtime_id=VALUES(showtime_id)", showtimeId);
        var rows = jdbc.query(
                "SELECT frozen FROM showtime_sale_gate WHERE showtime_id = ? FOR UPDATE",
                (rs, i) -> rs.getBoolean("frozen"), showtimeId);
        return !rows.isEmpty() && Boolean.TRUE.equals(rows.get(0));
    }

    public void setFrozen(long showtimeId, boolean frozen) {
        jdbc.update(
                "INSERT INTO showtime_sale_gate (showtime_id, frozen) VALUES (?, ?)"
                        + " ON DUPLICATE KEY UPDATE frozen = VALUES(frozen)",
                showtimeId, frozen);
    }

    // ---- 内部动作幂等回执 ----

    public int insertOperation(String operationId, String action, long showtimeId, int version) {
        return jdbc.update(
                "INSERT INTO internal_operation (operation_id, action, showtime_id, version, status)"
                        + " VALUES (?,?,?,?, 'IN_PROGRESS')",
                operationId, action, showtimeId, version);
    }

    public Optional<OperationRow> findByOperationId(String operationId) {
        return jdbc.query(
                        "SELECT operation_id, action, showtime_id, version, status, result_json"
                                + " FROM internal_operation WHERE operation_id = ?",
                        (rs, i) -> new OperationRow(
                                rs.getString("operation_id"),
                                rs.getString("action"),
                                rs.getLong("showtime_id"),
                                rs.getInt("version"),
                                rs.getString("status"),
                                rs.getString("result_json")),
                        operationId)
                .stream().findFirst();
    }

    public int markSucceeded(String operationId, String resultJson) {
        return jdbc.update(
                "UPDATE internal_operation SET status = 'SUCCEEDED', result_json = ? WHERE operation_id = ?",
                resultJson, operationId);
    }

    public int markManualReview(String operationId, String resultJson) {
        return jdbc.update(
                "UPDATE internal_operation SET status = 'MANUAL_REVIEW', result_json = ? WHERE operation_id = ?",
                resultJson, operationId);
    }

    // ---- 对账请求幂等 ----

    public record ReconcileResult(String requestId, int scanned, int repaired, int skipped) {
    }

    public Optional<ReconcileResult> findReconcileResult(String requestId) {
        return jdbc.query(
                        "SELECT request_id, scanned, repaired, skipped FROM reconcile_result WHERE request_id = ?",
                        (rs, i) -> new ReconcileResult(
                                rs.getString("request_id"),
                                rs.getInt("scanned"),
                                rs.getInt("repaired"),
                                rs.getInt("skipped")),
                        requestId)
                .stream().findFirst();
    }

    public void saveReconcileResult(String requestId, int scanned, int repaired, int skipped) {
        jdbc.update(
                "INSERT INTO reconcile_result (request_id, scanned, repaired, skipped) VALUES (?,?,?,?)",
                requestId, scanned, repaired, skipped);
    }
}
