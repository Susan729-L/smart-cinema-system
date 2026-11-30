package cn.jjq.cinema.schedule.governance;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SentinelRules {
    public static final String SHOWTIMES = "showtimes-query";
    public static final String TICKET_ENTRY = "ticket-entry";
    private final int showtimeQps;
    private final int ticketQps;

    public SentinelRules(@Value("${cinema.sentinel.showtime-qps:5}") int showtimeQps,
                         @Value("${cinema.sentinel.ticket-qps:10}") int ticketQps) {
        this.showtimeQps = showtimeQps;
        this.ticketQps = ticketQps;
    }

    @PostConstruct
    public void load() {
        FlowRuleManager.loadRules(List.of(qpsRule(SHOWTIMES, showtimeQps), qpsRule(TICKET_ENTRY, ticketQps)));
    }

    public static FlowRule qpsRule(String resource, int qps) {
        FlowRule rule = new FlowRule(resource);
        rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
        rule.setCount(qps);
        return rule;
    }

    // The future order module can call this guard at its ticket entry; no seat mutation occurs here.
    public static Entry checkTicketEntry() throws BlockException {
        return SphU.entry(TICKET_ENTRY);
    }
}
