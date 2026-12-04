package edu.cinema.checkin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 票券事实表。字段访问（@Id 标在字段上），与 sql/member5_checkin.sql 对齐。
 * 核销资格以 MySQL 主库为准，禁止用 Elasticsearch 结果判断能否核销。
 */
@Entity
@Table(name = "ticket")
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "ticket_code", nullable = false, unique = true, length = 64)
    public String ticketCode;

    @Column(name = "order_id", nullable = false)
    public Long orderId;

    @Column(name = "order_no", nullable = false, length = 64)
    public String orderNo;

    @Column(name = "showtime_id", nullable = false)
    public Long showtimeId;

    @Column(name = "showtime_seat_id", nullable = false)
    public Long showtimeSeatId;

    @Column(name = "seat_label", length = 32)
    public String seatLabel;

    @Column(name = "price", nullable = false, precision = 10, scale = 2)
    public BigDecimal price = BigDecimal.ZERO;

    @Column(name = "checked_in", nullable = false)
    public Integer checkedIn = 0;

    @Column(name = "status", nullable = false, length = 16)
    @org.hibernate.annotations.ColumnDefault("'VALID'")
    public String status = "VALID";

    @Column(name = "checked_at")
    public LocalDateTime checkedAt;

    @Column(name = "operator_id")
    public Long operatorId;

    public Ticket() {
    }
}
