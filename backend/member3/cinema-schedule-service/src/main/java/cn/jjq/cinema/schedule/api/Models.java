package cn.jjq.cinema.schedule.api;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class Models {
    private Models() {}

    public interface Create extends jakarta.validation.groups.Default {}
    public record MovieInput(@NotBlank @Size(max=200) String title, @Min(1) @Max(600) int duration,
                             @NotBlank @Size(max=100) String genre, @Size(max=10000) String description,
                             @Size(max=500) String posterUrl) {}
    public record Movie(long id, String title, int duration, String genre,
                        String description, String posterUrl, String status, LocalDateTime createdAt) {}
    public record Cinema(long id, String name, String address) {}
    public record Hall(long id, long cinemaId, String name, int rowsCount, int seatsPerRow) {}
    public record HallInput(@NotBlank @Size(max=100) String name, @Min(1) @Max(50) int rowsCount,
                            @Min(1) @Max(50) int seatsPerRow) {
        @AssertTrue public boolean isCapacityValid(){return (long)rowsCount*seatsPerRow<=500;}
    }
    public record ShowtimeInput(@NotNull @Positive Long movieId, @NotNull @Positive Long hallId,
                                @NotNull @Future(groups=Create.class) LocalDateTime startTime,
                                @NotNull @DecimalMin("0.00") @Digits(integer=8,fraction=2) BigDecimal price) {
        @AssertTrue public boolean isTimeInDatabaseRange() {
            return startTime == null || (startTime.getYear() >= 1000 && startTime.getYear() <= 9998);
        }
    }
    public record Showtime(long id, long movieId, long cinemaId, long hallId,
                           LocalDateTime startTime, LocalDateTime endTime,
                           BigDecimal price, String status, LocalDateTime createdAt,String saleStatus,long version,
                           String initializationMode,long initializedVersion,LocalDateTime saleCutoff,String operationId) {
        public Showtime(long id,long movieId,long cinemaId,long hallId,LocalDateTime startTime,LocalDateTime endTime,
                        BigDecimal price,String status,LocalDateTime createdAt){
            this(id,movieId,cinemaId,hallId,startTime,endTime,price,status,createdAt,"NOT_OPEN",0,"NONE",-1,startTime.minusMinutes(5),null);
        }
    }
    public record Seat(long seatId,String seatCode,String seatNo,int row,int number) {}
    public record OperationCommand(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{8,64}") String operationId,
                                   @NotNull @PositiveOrZero Long version) {}
    /** Order-owned occupancy contract. Null IDs mean unavailable, never a fabricated initialized record. */
    public record SeatStatus(String seatNo, String status, Long seatId, Long showtimeSeatId, Integer row, Integer number) {
        public SeatStatus(String seatNo,String status){this(seatNo,status,null,null,null,null);}
        @com.fasterxml.jackson.annotation.JsonProperty("seatCode") public String seatCode(){return seatNo;}
    }
    public record ApiError(int code, String message, String traceId) {
        public ApiError(int code,String message){this(code,message,cn.jjq.cinema.schedule.support.TraceContext.current());}
    }
}
