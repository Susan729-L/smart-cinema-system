package cn.jjq.cinema.coordinator;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import java.time.Instant;
import java.util.*;

/** Disposable in-memory protocol simulator; NEVER a production order system. */
@Profile("mock-orders") @RestController
public class MockOrderController {
    public record Order(String id,String orderStatus,Instant expiresAt,String seatStatus) {}
    private final List<Order> orders=new ArrayList<>(List.of(
        new Order("expired-held","HELD",Instant.EPOCH,"HELD"),
        new Order("paid-wrong","PAID",null,"HELD"),
        new Order("cancelled-held","CANCELLED",null,"HELD"),
        new Order("normal-paid","PAID",null,"SOLD")));
    private final Map<String,ReconciliationClient.ReconcileResponse> completed=new LinkedHashMap<>();
    private final List<Map<String,Object>> audit=new ArrayList<>();
    private int effects;
    @Value("${ORDER_RECONCILE_BEARER_TOKEN:}") private String token="";
    @PostMapping("/internal/orders/reconcile")
    public synchronized ReconciliationClient.ReconcileResponse reconcile(
            @RequestBody ReconciliationClient.ReconcileRequest request,
            @RequestHeader(value="X-Coordinator-Instance",defaultValue="manual") String caller,
            @RequestHeader(value="Authorization",defaultValue="") String authorization) {
        if(!token.isBlank() && !java.security.MessageDigest.isEqual(("Bearer "+token).getBytes(java.nio.charset.StandardCharsets.UTF_8),authorization.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if(request.requestId()==null || request.requestId().isBlank() || request.requestId().length()>128 || request.batchSize()<1 || request.batchSize()>1000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"invalid batch/request ID");
        boolean duplicate=completed.containsKey(request.requestId());
        if(audit.size()>=1000) audit.remove(0);
        audit.add(Map.of("at",Instant.now().toString(),"caller",caller,"requestId",request.requestId(),"duplicate",duplicate,
                "traceId",cn.jjq.cinema.coordinator.support.TraceContext.current()));
        if(duplicate) return completed.get(request.requestId());
        if(completed.size()>=10000) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"mock dedup capacity reached; restart disposable simulator");
        int scanned=0,repaired=0;
        for(int i=0;i<orders.size() && scanned<request.batchSize();i++) {
            Order o=orders.get(i); scanned++;
            String desired=o.seatStatus();
            String status=o.orderStatus();
            if("HELD".equals(status) && o.expiresAt()!=null && o.expiresAt().isBefore(Instant.now())) {desired="AVAILABLE";status="CANCELLED";}
            else if("PAID".equals(status)) desired="SOLD";
            else if("CANCELLED".equals(status)) desired="AVAILABLE";
            if(!desired.equals(o.seatStatus()) || !status.equals(o.orderStatus())) {
                orders.set(i,new Order(o.id(),status,o.expiresAt(),desired)); repaired++; effects++;
            }
        }
        var result=new ReconciliationClient.ReconcileResponse(scanned,repaired,scanned-repaired);
        completed.put(request.requestId(),result);
        return result;
    }
    @GetMapping("/demo/mock-orders/state") public synchronized Map<String,Object> state(){
        return Map.of("orders",List.copyOf(orders),"repairEffects",effects,"audit",List.copyOf(audit),"dedupCount",completed.size(),"mode","mock-only-volatile");
    }
}
