package cn.jjq.cinema.schedule.integration;

import cn.jjq.cinema.schedule.api.ApiException;
import cn.jjq.cinema.schedule.api.Models;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.util.List;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="cinema.orders.transport",havingValue="unconnected",matchIfMissing=true)
@Component
public class UnconnectedOrderAdapter implements OrderIntegrationPort {
    private static final Logger log = LoggerFactory.getLogger(UnconnectedOrderAdapter.class);
    private final boolean demoCancellation;
    @Value("${cinema.demo-allow-update-without-order-check:false}")
    private boolean demoUpdate;

    @Override public OrderContracts.Result exchange(String action,long id,OrderContracts.Command command) {
        if(!(demoCancellation||demoUpdate)) return OrderIntegrationPort.super.exchange(action,id,command);
        log.warn("MOCK-ONLY local classroom adapter action={} showtime={} operation={}",action,id,command.operationId());
        return new OrderContracts.Result(command.operationId(),command.version(),"MOCK","SUCCEEDED",command.seats()==null?0:command.seats().size(),0,0,0,0,0,java.util.List.of());
    }
    @Override
    public void beforeShowtimeUpdate(Models.Showtime previous, Models.ShowtimeInput proposed) {
        if (!demoUpdate) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "订单协调接口尚未接入，禁止修改场次关键字段");
        log.warn("DEV MODE: update showtime={} without order check", previous.id());
    }

    public UnconnectedOrderAdapter(@Value("${cinema.demo-allow-cancel-without-order-check:false}") boolean demoCancellation) {
        this.demoCancellation = demoCancellation;
    }

    @Override
    public void beforeShowtimeCancellation(Models.Showtime showtime) {
        if (!demoCancellation)
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "订单协调接口尚未接入，禁止取消场次");
        log.warn("DEV MODE: cancel showtime={} without order check", showtime.id());
    }

    @Override
    public List<Models.SeatStatus> seatsForShowtime(long showtimeId) {
        throw new ApiException(HttpStatus.NOT_IMPLEMENTED, "座位占用状态由订单服务提供，接口尚未接入");
    }
}
