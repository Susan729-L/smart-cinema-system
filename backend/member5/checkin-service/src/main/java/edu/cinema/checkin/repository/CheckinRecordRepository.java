package edu.cinema.checkin.repository;

import edu.cinema.checkin.model.CheckinRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CheckinRecordRepository extends JpaRepository<CheckinRecord, Long> {

    boolean existsByTicketId(Long ticketId);

    Optional<CheckinRecord> findByTicketId(Long ticketId);
}
