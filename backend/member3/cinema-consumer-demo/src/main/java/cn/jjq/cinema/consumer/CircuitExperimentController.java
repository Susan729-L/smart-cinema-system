package cn.jjq.cinema.consumer;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import java.util.Map;

/** Isolated deterministic experiment; not an order/ticket endpoint. */
@Profile("governance-demo")
@RestController
public class CircuitExperimentController {
    private final CallCircuit circuit;
    public CircuitExperimentController(CallCircuit circuit) { this.circuit=circuit; }
    @GetMapping("/demo/circuit-experiment")
    public Map<String,Object> experiment(@RequestParam(defaultValue="false") boolean fail) {
        return circuit.call(CallCircuit.EXPERIMENT,() -> {
            if(fail) throw new org.springframework.web.client.ResourceAccessException("simulated downstream failure");
            return Map.of("result","normal-or-successful-probe","resource",CallCircuit.EXPERIMENT);
        });
    }
}
