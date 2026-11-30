package cn.jjq.cinema.consumer;

import com.alibaba.csp.sentinel.*;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.*;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.function.Supplier;

@Component
public class CallCircuit {
    public static final String DOWNSTREAM="schedule-downstream";
    public static final String EXPERIMENT="schedule-experiment";
    public static class Open extends RuntimeException {}
    public static DegradeRule rule(String resource) {
        return new DegradeRule(resource).setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_COUNT)
                .setCount(2).setMinRequestAmount(3).setStatIntervalMs(10000).setTimeWindow(3);
    }
    @PostConstruct public void load() { DegradeRuleManager.loadRules(List.of(rule(DOWNSTREAM),rule(EXPERIMENT))); }
    public <T> T call(String resource,Supplier<T> request) {
        Entry entry=null;
        try {
            entry=SphU.entry(resource,EntryType.OUT);
            return request.get();
        } catch(BlockException ex) { throw new Open(); }
        catch(RuntimeException ex) {
            // A downstream 429 is flow control, not a downstream service exception.
            if (!(ex instanceof org.springframework.web.client.HttpClientErrorException.TooManyRequests))
                Tracer.traceEntry(ex,entry);
            throw ex;
        } finally { if(entry!=null) entry.exit(); }
    }
}
