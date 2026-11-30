package cn.jjq.cinema.schedule;
import cn.jjq.cinema.schedule.service.RetryingLocalTransactions;
import cn.jjq.cinema.schedule.api.ApiException;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpStatus;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
class LocalTransactionRetryTest {
    JdbcTemplate db;RetryingLocalTransactions tx;
    @BeforeEach void init(){var ds=new DriverManagerDataSource("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","");db=new JdbcTemplate(ds);db.execute("CREATE TABLE effects(id INT)");tx=new RetryingLocalTransactions(new DataSourceTransactionManager(ds));}
    @Test void failedLocalWriteIsRolledBackBeforeRetry(){var tries=new AtomicInteger();tx.execute(()->{db.update("INSERT INTO effects VALUES(1)");if(tries.incrementAndGet()==1)throw new CannotAcquireLockException("simulated deadlock victim");return null;});assertEquals(2,tries.get());assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM effects",Integer.class));}
    @Test void exhaustedRetriesRollbackAndReturnRecoverable503(){var tries=new AtomicInteger();var error=assertThrows(ApiException.class,()->tx.execute(()->{tries.incrementAndGet();db.update("INSERT INTO effects VALUES(1)");throw new CannotAcquireLockException("injected");}));assertEquals(HttpStatus.SERVICE_UNAVAILABLE,error.status());assertEquals(3,tries.get());assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM effects",Integer.class));}
    @Test void businessConflictIsNeverRetried(){var tries=new AtomicInteger();assertThrows(ApiException.class,()->tx.execute(()->{tries.incrementAndGet();throw new ApiException(HttpStatus.CONFLICT,"business constraint");}));assertEquals(1,tries.get());}
}
