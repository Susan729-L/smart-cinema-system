package cn.jjq.cinema.schedule.service;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import cn.jjq.cinema.schedule.api.*;
import org.springframework.http.HttpStatus;
import java.time.*;
@Component
public class BusinessRules {
    public final int rows,columns,seats,duration,clearance,stopSale;
    public final ZoneId zone;
    public BusinessRules(@Value("${cinema.rules.max-rows:50}") int rows,@Value("${cinema.rules.max-columns:50}") int columns,
            @Value("${cinema.rules.max-seats:500}") int seats,@Value("${cinema.rules.max-duration:600}") int duration,
            @Value("${cinema.rules.clearance-minutes:15}") int clearance,@Value("${cinema.rules.stop-sale-minutes:5}") int stopSale,
            @Value("${cinema.rules.zone:Asia/Shanghai}") String zone) {
        if(rows<1||rows>50||columns<1||columns>50||seats<1||seats>500||duration<1||duration>600||clearance<0||clearance>120||stopSale<0||stopSale>120)
            throw new IllegalArgumentException("invalid business rule bounds");
        this.rows=rows;this.columns=columns;this.seats=seats;this.duration=duration;this.clearance=clearance;this.stopSale=stopSale;this.zone=ZoneId.of(zone);
    }
    public LocalDateTime now(){return LocalDateTime.now(zone);}
    public void hall(Models.HallInput input){
        if(input.rowsCount()<1||input.rowsCount()>rows||input.seatsPerRow()<1||input.seatsPerRow()>columns||(long)input.rowsCount()*input.seatsPerRow()>seats)
            throw new ApiException(HttpStatus.BAD_REQUEST,"影厅布局超出课程配置上限");
    }
}
