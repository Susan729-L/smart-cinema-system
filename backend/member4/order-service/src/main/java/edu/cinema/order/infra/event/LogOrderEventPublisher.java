package edu.cinema.order.infra.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.port.OrderEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/** 日志桩发布器（本地无 MQ 时的降级）：只打印事件，不宣称已发布。 */
public class LogOrderEventPublisher implements OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LogOrderEventPublisher.class);

    private final ObjectMapper mapper;

    public LogOrderEventPublisher(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean publish(OrderEvent event) {
        try {
            log.info("order_event_stub eventType={} aggregateId={} payload={}",
                    event.eventType(), event.aggregateId(), mapper.writeValueAsString(event.payload()));
        } catch (Exception e) {
            log.warn("order_event_stub serialize failed eventType={}", event.eventType(), e);
        }
        return true;
    }
}
