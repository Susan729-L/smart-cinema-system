package edu.cinema.checkin.service;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.LocalDateTime;
import static org.assertj.core.api.Assertions.*;

/** H2共享事务回归，不能解释为跨服务/MySQL并发证明。 */
@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never"})
class CheckinEligibilityGuardTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    final LocalDateTime start=LocalDateTime.of(2026,12,20,10,0);
    CheckinEligibilityGuard guard;
    @BeforeEach void setUp(){
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS schedule_test");
        jdbc.execute("CREATE TABLE IF NOT EXISTS schedule_test.showtime(id BIGINT PRIMARY KEY,status VARCHAR(32),start_time TIMESTAMP,end_time TIMESTAMP)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS orders(id BIGINT PRIMARY KEY,order_no VARCHAR(64),status VARCHAR(16),showtime_id BIGINT)");
        jdbc.update("DELETE FROM schedule_test.showtime");jdbc.update("DELETE FROM orders");jdbc.update("DELETE FROM ticket");
        jdbc.update("INSERT INTO schedule_test.showtime VALUES (1,'SCHEDULED',?,?)",start,start.plusHours(2));
        jdbc.update("INSERT INTO orders VALUES(1,'O1','PAID',1)");
        jdbc.update("INSERT INTO ticket(id,ticket_code,order_id,order_no,showtime_id,showtime_seat_id,price,checked_in,status) VALUES(1,'T1',1,'O1',1,1,35,0,'VALID')");
        guard=new CheckinEligibilityGuard(jdbc,true,"schedule_test",true,30,15);
    }
    String reject(LocalDateTime time){return guard.reject(1,"O1",1,time);}
    @Test void includesBothWindowBoundaries(){
        assertThat(reject(start.minusMinutes(30))).isNull();assertThat(reject(start.plusMinutes(15))).isNull();
        assertThat(reject(start.minusMinutes(30).minusNanos(1))).isEqualTo("CHECKIN_TOO_EARLY");
        assertThat(reject(start.plusMinutes(15).plusNanos(1))).isEqualTo("CHECKIN_TOO_LATE");
    }
    @Test void cancelledFinishedAndCancellingCannotCheckIn(){
        for(String state:new String[]{"CANCELLED","CANCELLING","FINISHED"}){
            jdbc.update("UPDATE schedule_test.showtime SET status=?",state);
            assertThat(reject(start)).isEqualTo("SHOWTIME_NOT_CHECKINABLE");
        }
    }
    @Test void refundedOrderIsRejected(){
        jdbc.update("UPDATE orders SET status='REFUNDED'");
        assertThat(reject(start)).isEqualTo("ORDER_NOT_PAID");
    }
    @Test void voidedAndRedeemedTicketsAreRejected(){
        jdbc.update("UPDATE ticket SET status='VOIDED'");assertThat(reject(start)).isEqualTo("TICKET_VOIDED");
        jdbc.update("UPDATE ticket SET status='VALID',checked_in=1");assertThat(reject(start)).isEqualTo("ALREADY_CHECKED_IN");
    }
    @Test void orderAndTicketShowtimeMustAgree(){
        jdbc.update("UPDATE orders SET showtime_id=2");assertThat(reject(start)).isEqualTo("WRONG_SHOWTIME");
    }
    @Test void legacySeedInsertGetsValidDefault(){
        jdbc.update("INSERT INTO ticket(id,ticket_code,order_id,order_no,showtime_id,showtime_seat_id,price,checked_in) VALUES(2,'T2',1,'O1',1,2,35,0)");
        assertThat(jdbc.queryForObject("SELECT status FROM ticket WHERE id=2",String.class)).isEqualTo("VALID");
    }
    @Test void requiresTransaction(){
        // 挂起DataJpaTest事务，证明闸门不能被无事务调用。
        var t=new TransactionTemplate(tx);t.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
        t.executeWithoutResult(s->assertThatThrownBy(()->reject(start)).isInstanceOf(IllegalStateException.class));
    }
    @Test void invalidSchemaCannotBecomeSql(){
        assertThatThrownBy(()->new CheckinEligibilityGuard(jdbc,true,"a;drop",true,30,15)).isInstanceOf(IllegalArgumentException.class);
    }
}
