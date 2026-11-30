package cn.jjq.cinema.schedule.service;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.jdbc.core.JdbcTemplate;
@Component
public class ShowtimeMaintenance {
    private final JdbcTemplate db;private final BusinessRules rules;
    public ShowtimeMaintenance(JdbcTemplate db,BusinessRules rules){this.db=db;this.rules=rules;}
    @Scheduled(fixedDelayString="${cinema.maintenance.interval-ms:60000}",initialDelayString="${cinema.maintenance.interval-ms:60000}")
    public void finish(){db.update("UPDATE showtime SET sale_status='CLOSED',version=version+1,updated_at=CURRENT_TIMESTAMP WHERE status='SCHEDULED' AND sale_status='OPEN' AND sale_cutoff<=?",rules.now());db.update("UPDATE showtime SET status='FINISHED',sale_status='CLOSED',version=version+1,updated_at=CURRENT_TIMESTAMP WHERE status='SCHEDULED' AND end_time<=?",rules.now());}
}
