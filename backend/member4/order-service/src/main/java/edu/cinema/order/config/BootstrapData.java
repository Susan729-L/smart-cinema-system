package edu.cinema.order.config;

import edu.cinema.order.infra.schedule.StubScheduleGateway;
import edu.cinema.order.port.ScheduleGateway;
import edu.cinema.order.repo.SeatRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 本地开发数据初始化：把桩排期场次 1 的 10 个物理座位初始化到 showtime_seat
 * （对应成员3 initialize 动作的语义；仅 local profile）。
 */
@Configuration
@Profile("local")
public class BootstrapData {

    private static final Logger log = LoggerFactory.getLogger(BootstrapData.class);

    @Bean
    public CommandLineRunner bootstrapLocalSeats(SeatRepository seats, ScheduleGateway schedule) {
        return args -> {
            if (!(schedule instanceof StubScheduleGateway stub)) {
                return;
            }
            int created = 0;
            for (ScheduleGateway.PhysicalSeat seat : stub.getHallSeats(StubScheduleGateway.HALL_ID)) {
                created += seats.upsertIgnore(StubScheduleGateway.SHOWTIME_ID,
                        seat.seatId(), seat.seatCode(), seat.row(), seat.number());
            }
            log.info("bootstrap showtimeId={} seats initialized={} total={}",
                    StubScheduleGateway.SHOWTIME_ID, created,
                    seats.countAll(StubScheduleGateway.SHOWTIME_ID));
        };
    }
}
