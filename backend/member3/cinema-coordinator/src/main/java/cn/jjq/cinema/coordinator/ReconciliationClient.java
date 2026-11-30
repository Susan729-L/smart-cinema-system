package cn.jjq.cinema.coordinator;

public interface ReconciliationClient {
    ReconcileResponse reconcile(ReconcileRequest request);

    record ReconcileRequest(int batchSize, String requestId) {}
    record ReconcileResponse(int scanned, int repaired, int skipped) {}
}
