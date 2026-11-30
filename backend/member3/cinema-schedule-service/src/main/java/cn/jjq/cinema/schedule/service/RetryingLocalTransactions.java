package cn.jjq.cinema.schedule.service;

import cn.jjq.cinema.schedule.api.ApiException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.function.Supplier;

/** Bounded retries of local DB transactions only. Never put an HTTP/order call in this boundary. */
public final class RetryingLocalTransactions {
    private final TransactionTemplate template;
    public RetryingLocalTransactions(PlatformTransactionManager manager){
        template=new TransactionTemplate(manager);template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    public <T>T execute(Supplier<T> work){
        for(int attempt=1;attempt<=3;attempt++){
            try{return template.execute(status->work.get());}
            catch(PessimisticLockingFailureException ex){
                if(attempt==3)throw unavailable();
                try{Thread.sleep(10L*attempt);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw unavailable();}
            }
        }
        throw unavailable();
    }
    private ApiException unavailable(){return new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"本地事务锁冲突，请按原operationId重试");}
}
