package cn.jjq.cinema.coordinator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;


@Component
@org.springframework.context.annotation.Profile("!mock-orders")
public class OrderReconciliationClient implements ReconciliationClient {
    private static final Logger log = LoggerFactory.getLogger(OrderReconciliationClient.class);
    private final boolean dryRun;
    private final String orderUrl;
    private final RestClient rest;
    @Value("${ORDER_RECONCILE_BEARER_TOKEN:}") private String token="";
    @Value("${cinema.coordinator.instance-id:local}") private String caller="local";

    public OrderReconciliationClient(@Value("${cinema.coordinator.dry-run:true}") boolean dryRun,
                                     @Value("${cinema.coordinator.order-url:}") String orderUrl) {
        this.dryRun = dryRun;
        this.orderUrl = orderUrl;
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        this.rest = RestClient.builder().requestFactory(factory)
                .requestInterceptor(cn.jjq.cinema.coordinator.support.TraceContext.propagation()).build();
        if (!dryRun && orderUrl.isBlank()) throw new IllegalArgumentException("ORDER_RECONCILE_URL is required outside dry-run");
    }

    @Override
    public ReconcileResponse reconcile(ReconcileRequest request) {
        if (dryRun) {
            log.info("dry-run reconcile requestId={} batchSize={}", request.requestId(), request.batchSize());
            return new ReconcileResponse(0, 0, 0);
        }
        ReconcileResponse response = rest.post().uri(orderUrl).headers(headers -> {
            if(!token.isBlank()) headers.setBearerAuth(token);
            headers.set("X-Coordinator-Instance",caller);
        }).body(request).retrieve().body(ReconcileResponse.class);
        if (response == null) throw new IllegalStateException("empty reconciliation response");
        return response;
    }
}
