package edu.cinema.checkin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** 检票流水：ticket_id 唯一，保证一张票只能产生一次成功核销记录。 */
@Entity
@Table(name = "checkin_record")
public class CheckinRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "ticket_id", nullable = false, unique = true)
    public Long ticketId;

    @Column(name = "ticket_code", nullable = false, length = 64)
    public String ticketCode;

    @Column(name = "order_no", nullable = false, length = 64)
    public String orderNo;

    @Column(name = "showtime_id", nullable = false)
    public Long showtimeId;

    @Column(name = "operator_id", nullable = false)
    public Long operatorId;

    @Column(name = "operator_name", nullable = false, length = 64)
    public String operatorName;

    @Column(name = "checkin_no", nullable = false, unique = true, length = 64)
    public String checkinNo;

    @Column(name = "checked_at", nullable = false)
    public LocalDateTime checkedAt;

    public CheckinRecord() {
    }

    public CheckinRecord(Long ticketId, String ticketCode, String orderNo, Long showtimeId,
                         Long operatorId, String operatorName, String checkinNo, LocalDateTime checkedAt) {
        this.ticketId = ticketId;
        this.ticketCode = ticketCode;
        this.orderNo = orderNo;
        this.showtimeId = showtimeId;
        this.operatorId = operatorId;
        this.operatorName = operatorName;
        this.checkinNo = checkinNo;
        this.checkedAt = checkedAt;
    }
}
