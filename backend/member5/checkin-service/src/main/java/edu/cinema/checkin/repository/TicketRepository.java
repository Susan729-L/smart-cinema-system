package edu.cinema.checkin.repository;

import edu.cinema.checkin.model.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    /** 核销资格视图：必须 join 主库 orders，ES 结果不作为依据。 */
    interface TicketView {
        Long getId();
        String getTicketCode();
        Long getShowtimeId();
        String getOrderNo();
        String getOrderStatus();
        Integer getCheckedIn();
    }

    @Query(value = "select t.id as id, t.ticket_code as ticketCode, t.showtime_id as showtimeId, "
            + "t.order_no as orderNo, o.status as orderStatus, t.checked_in as checkedIn "
            + "from ticket t join orders o on o.id = t.order_id where t.ticket_code = :code",
            nativeQuery = true)
    Optional<TicketView> findViewByTicketCode(@Param("code") String code);

    /**
     * 一次性核销的原子闸门：只有 checked_in = 0 的行会被更新。
     * 返回 0 即表示已被核销或票券不存在，调用方据此返回 ALREADY_CHECKED_IN。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Ticket t set t.checkedIn = 1, t.checkedAt = :now, t.operatorId = :operatorId "
            + "where t.id = :id and t.checkedIn = 0 and t.status = 'VALID'")
    int checkIn(@Param("id") Long id,
                @Param("now") LocalDateTime now,
                @Param("operatorId") Long operatorId);
}
