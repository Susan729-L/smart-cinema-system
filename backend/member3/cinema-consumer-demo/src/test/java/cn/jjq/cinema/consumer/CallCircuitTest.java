package cn.jjq.cinema.consumer;

import org.junit.jupiter.api.Test;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CallCircuitTest {
    @Test void realSentinelOpensBlocksAndProbesRecovery() throws Exception {
        String resource="test-circuit-"+System.nanoTime();
        DegradeRuleManager.loadRules(List.of(CallCircuit.rule(resource)));
        var circuit=new CallCircuit();
        AtomicInteger called=new AtomicInteger();
        assertEquals("ok",circuit.call(resource,()->"ok"));
        for(int i=0;i<3;i++) assertThrows(IllegalStateException.class,()->circuit.call(resource,()->{
            called.incrementAndGet(); throw new IllegalStateException("down");
        }));
        assertThrows(CallCircuit.Open.class,()->circuit.call(resource,()->{called.incrementAndGet();return "wrong";}));
        assertEquals(3,called.get());
        Thread.sleep(3200);
        assertEquals("probe",circuit.call(resource,()->"probe"));
        assertEquals("normal",circuit.call(resource,()->"normal"));
        DegradeRuleManager.loadRules(List.of());
    }
}
