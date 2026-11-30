package cn.jjq.cinema.coordinator;

import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClient;
import org.slf4j.*;

/** Only calls the schedule saga API; never writes order/refund tables. */
@Component @Profile("!mock-orders")
public class CancellationCompensator {
    private static final Logger log=LoggerFactory.getLogger(CancellationCompensator.class);
    private final LeaderCoordinator leader;private final RestClient client;private final boolean enabled;private final String base,token;
    public CancellationCompensator(LeaderCoordinator leader,boolean enabled,String base,String token){this(leader,enabled,base,token,"");}
    @org.springframework.beans.factory.annotation.Autowired
    public CancellationCompensator(LeaderCoordinator leader,@Value("${CANCELLATION_COMPENSATION_ENABLED:false}") boolean enabled,
            @Value("${SCHEDULE_INTERNAL_URL:http://localhost:8081}") String base,@Value("${SCHEDULE_SERVICE_BEARER_TOKEN:}") String legacy,
            @Value("${SCHEDULE_COORDINATOR_BEARER_TOKEN:}") String scoped){
        this.leader=leader;this.enabled=enabled;this.base=base;this.token=scoped.isBlank()?legacy:scoped;
        var factory=new org.springframework.http.client.SimpleClientHttpRequestFactory();factory.setConnectTimeout(3000);factory.setReadTimeout(10000);client=RestClient.builder().requestFactory(factory).requestInterceptor(cn.jjq.cinema.coordinator.support.TraceContext.propagation()).build();
    }
    @Scheduled(fixedDelayString="${cinema.coordinator.interval-ms:30000}")
    public void scan(){
        if(!enabled||!leader.hasLeadership())return;
        try(var trace=cn.jjq.cinema.coordinator.support.TraceContext.task("cancellation-"+java.util.UUID.randomUUID())){
            String[] operations=client.get().uri(base+"/internal/cancellations/pending").headers(h->{if(!token.isBlank())h.setBearerAuth(token);}).retrieve().body(String[].class);
            if(operations==null)return;
            for(String operation:operations){
                if(!leader.hasLeadership()){log.warn("instance={} compensation stopped after leadership lost",leader.instanceId());return;}
                if(operation==null||!operation.matches("[A-Za-z0-9_-]{8,64}")){log.warn("invalid compensation operation identifier skipped");continue;}
                try(var tag=cn.jjq.cinema.coordinator.support.TraceContext.tag("operationId",operation)){
                client.get().uri(base+"/internal/operations/"+operation).headers(h->{if(!token.isBlank())h.setBearerAuth(token);}).retrieve().toBodilessEntity();
                if(!leader.hasLeadership())return;
                client.post().uri(base+"/internal/operations/"+operation+"/retry").headers(h->{if(!token.isBlank())h.setBearerAuth(token);h.set("X-Coordinator-Instance",leader.instanceId());}).retrieve().toBodilessEntity();
                log.info("instance={} role=LEADER compensation operationId={}",leader.instanceId(),operation);
                }
            }
        }catch(Exception ex){log.warn("instance={} compensation call failed; durable operation retained",leader.instanceId());}
    }
}
