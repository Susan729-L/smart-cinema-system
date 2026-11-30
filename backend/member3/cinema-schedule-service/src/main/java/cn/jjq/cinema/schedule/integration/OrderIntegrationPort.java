package cn.jjq.cinema.schedule.integration;

import cn.jjq.cinema.schedule.api.Models;
import java.util.List;

/** The order module owns ticket state and must implement this boundary during integration. */
public interface OrderIntegrationPort {
    default OrderContracts.Result progress(String operationId){return null;}
    default OrderContracts.Result exchange(String action,long showtimeId,OrderContracts.Command command) {
        throw new cn.jjq.cinema.schedule.api.ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"订单适配器尚未接入");
    }
    void beforeShowtimeUpdate(Models.Showtime previous, Models.ShowtimeInput proposed);
    void beforeShowtimeCancellation(Models.Showtime showtime);
    List<Models.SeatStatus> seatsForShowtime(long showtimeId);
}
