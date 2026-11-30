package cn.jjq.cinema.consumer;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.util.List;

@RestController
public class DiscoveryDemoController {
    private static final String SCHEDULE_SERVICE = "cinema-schedule-service";
    private final DiscoveryClient discovery;
    private final RestTemplate client;
    private final CallCircuit circuit;

    public DiscoveryDemoController(DiscoveryClient discovery, RestTemplate client) {
        this(discovery,client,new CallCircuit());
    }
    @org.springframework.beans.factory.annotation.Autowired
    public DiscoveryDemoController(DiscoveryClient discovery, RestTemplate client,CallCircuit circuit) {
        this.circuit=circuit;
        this.discovery = discovery;
        this.client = client;
    }

    @GetMapping("/demo/instances")
    public List<InstanceView> instances() {
        return discovery.getInstances(SCHEDULE_SERVICE).stream()
                .map(i -> new InstanceView(i.getServiceId(), i.getHost(), i.getPort(), i.isSecure()))
                .toList();
    }

    @GetMapping("/demo/showtimes")
    public JsonNode showtimes(jakarta.servlet.http.HttpServletResponse response) {
        var downstream=circuit.call(CallCircuit.DOWNSTREAM, () -> client.getForEntity("http://" + SCHEDULE_SERVICE + "/api/showtimes", JsonNode.class));
        String instance=downstream.getHeaders().getFirst("X-Schedule-Instance");
        if(instance!=null) response.setHeader("X-Schedule-Instance",instance);
        return downstream.getBody();
    }

    public record InstanceView(String serviceId, String host, int port, boolean secure) {}

    @Configuration
    static class ClientConfiguration {
        @Bean
        @LoadBalanced
        RestTemplate serviceClient() {
            var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(3000);
            factory.setReadTimeout(5000);
            var client=new RestTemplate(factory);
            client.getInterceptors().add(cn.jjq.cinema.consumer.support.TraceContext.propagation());
            return client;
        }
    }
}
