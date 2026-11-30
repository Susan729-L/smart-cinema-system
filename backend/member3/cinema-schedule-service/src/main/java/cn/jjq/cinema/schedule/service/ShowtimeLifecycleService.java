package cn.jjq.cinema.schedule.service;

import cn.jjq.cinema.schedule.api.*;
import cn.jjq.cinema.schedule.integration.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.function.Supplier;

/** Durable local saga. No HTTP call holds a MySQL transaction open. External effects require order-side idempotency. */
@Service
public class ShowtimeLifecycleService {
    private final JdbcTemplate db;
    private final ScheduleService schedule;
    private final OrderIntegrationPort orders;
    private final BusinessRules rules;
    private final ObjectMapper json;
    private final RetryingLocalTransactions tx;
    private final boolean allowMock;
    @Value("${cinema.cancellation.retry-age-seconds:30}") private int retryAge;
    public ShowtimeLifecycleService(JdbcTemplate db,ScheduleService schedule,OrderIntegrationPort orders,
            BusinessRules rules,ObjectMapper json,PlatformTransactionManager manager,@Value("${cinema.orders.allow-mock:false}") boolean allowMock){
        this.db=db;this.schedule=schedule;this.orders=orders;this.rules=rules;this.json=json;this.allowMock=allowMock;
        tx=new RetryingLocalTransactions(manager);
    }
    private <T>T transaction(Supplier<T> work){return tx.execute(work);}
    private <T>T prepare(String operation,Supplier<T> work){
        try{return transaction(work);}
        catch(ApiException ex){
            if(ex.status().is4xxClientError()&&db.queryForObject("SELECT COUNT(*) FROM operation_target WHERE operation_id=?",Integer.class,operation)==0)
                db.update("UPDATE business_operation SET status='REJECTED',error=? WHERE operation_id=? AND status='PENDING'",ex.getMessage(),operation);
            throw ex;
        }
    }
    private void conflict(String message){throw new ApiException(HttpStatus.CONFLICT,message);}
    public String newId(){return UUID.randomUUID().toString();}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    private <T>T decode(String value,Class<T> type){try{return json.readValue(value,type);}catch(Exception ex){throw new IllegalStateException(ex);}}
    private void claim(String id,String kind,long target,Object payload){
        validateOperation(id);
        String encoded=encode(payload);
        transaction(()->{
            db.update("INSERT INTO business_operation(operation_id,kind,target_id,payload,status) VALUES(?,?,?,?,'PENDING') ON DUPLICATE KEY UPDATE operation_id=operation_id",id,kind,target,encoded);
            Map<String,Object> prior=db.queryForMap("SELECT * FROM business_operation WHERE operation_id=? FOR UPDATE",id);
            if(!kind.equals(prior.get("kind"))||((Number)prior.get("target_id")).longValue()!=target||!decode(encoded,Object.class).equals(decode(String.valueOf(prior.get("payload")),Object.class)))conflict("operationId已用于其他请求，禁止复用");
            return null;
        });
    }
    private boolean done(String id){return "SUCCEEDED".equals(db.queryForObject("SELECT status FROM business_operation WHERE operation_id=?",String.class,id));}
    private void success(String id){db.update("UPDATE business_operation SET status='SUCCEEDED',error=NULL,updated_at=CURRENT_TIMESTAMP WHERE operation_id=?",id);}
    private void pending(String id,Exception ex){
        String message=ex instanceof ApiException?ex.getMessage():"订单调用或本地步骤失败，需幂等重试";
        db.update("UPDATE business_operation SET status='PENDING',error=?,updated_at=CURRENT_TIMESTAMP WHERE operation_id=? AND status NOT IN ('SUCCEEDED','MANUAL_REVIEW','SUPERSEDED','REJECTED')",message.substring(0,Math.min(1000,message.length())),id);
    }
    private void save(String id,long showtime,String phase,Object response){
        db.update("INSERT INTO operation_result(operation_id,showtime_id,phase,response) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE response=VALUES(response),updated_at=CURRENT_TIMESTAMP",id,showtime,phase,encode(response));
    }
    private String stored(String id,long showtime,String phase){return db.query("SELECT response FROM operation_result WHERE operation_id=? AND showtime_id=? AND phase=?",(r,n)->r.getString(1),id,showtime,phase).stream().findFirst().orElse(null);}
    private Models.Showtime lock(long id){
        if(db.query("SELECT id FROM showtime WHERE id=? FOR UPDATE",(r,n)->r.getLong(1),id).isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"场次不存在");
        return schedule.showtime(id);
    }
    private void version(Models.Showtime value,Long expected){if(expected!=null&&value.version()!=expected)conflict("场次版本已变化，请重新获取后提交");}
    private void editable(Models.Showtime value){if(!"SCHEDULED".equals(value.status())||!value.startTime().isAfter(rules.now()))conflict("已开场、取消中、已取消或已结束场次禁止普通修改");}
    private boolean owned(Models.Showtime value,String id){return id.equals(value.operationId());}
    private void reserve(Models.Showtime value,String id,Long expected){
        if(owned(value,id))return;
        if(value.operationId()!=null&&db.queryForObject("SELECT COUNT(*) FROM business_operation WHERE operation_id=? AND status<>'SUCCEEDED'",Integer.class,value.operationId())>0)conflict("场次已有未完成操作，请先处理原operationId");
        editable(value);version(value,expected);
        save(id,value.id(),"previous",value);
        db.update("UPDATE showtime SET sale_status='CLOSED',version=version+1,operation_id=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",id,value.id());
        db.update("INSERT INTO operation_target(operation_id,showtime_id) VALUES(?,?) ON DUPLICATE KEY UPDATE showtime_id=showtime_id",id,value.id());
    }
    private OrderContracts.Result exchange(String root,String action,Models.Showtime value,List<OrderContracts.SeatRef> seats){
        try(var trace=cn.jjq.cinema.schedule.support.TraceContext.tag("operationId",root)){
        String phaseId=root+"-"+value.id()+"-"+action;
        var request=new OrderContracts.Command(phaseId,value.version(),"course-v1-"+action,seats);
        OrderContracts.Result result="cancel".equals(action)?orders.progress(phaseId):null;
        if(result==null)result=orders.exchange(action,value.id(),request);
        if(result==null||!phaseId.equals(result.operationId())||result.version()!=value.version())throw new ApiException(HttpStatus.BAD_GATEWAY,"订单响应标识或版本错误");
        save(root,value.id(),action,result);
        if(!"FORMAL".equals(result.mode())&&!(allowMock&&"MOCK".equals(result.mode())))throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"禁止将Mock结果标记为正式订单初始化或取消成功");
        if(!result.complete()){
            if(result.anomalies()!=null&&!result.anomalies().isEmpty())db.update("UPDATE business_operation SET status='MANUAL_REVIEW',error='订单存在异常，需人工核对',updated_at=CURRENT_TIMESTAMP WHERE operation_id=? AND status<>'SUCCEEDED'",root);
            throw new ApiException(HttpStatus.CONFLICT,"订单处理尚未完成或存在已核销异常，请查询操作进度");
        }
        if("cancel".equals(action)&&(result.pendingOrders()!=0||result.paidOrders()!=0||result.refundedAmount()==null||result.refundedAmount().signum()<0))
            throw new ApiException(HttpStatus.BAD_GATEWAY,"订单仍有未完成项或退款回执不合法，禁止标记取消成功");
        org.slf4j.LoggerFactory.getLogger(ShowtimeLifecycleService.class).info("order_phase operationId={} showtimeId={} phase={} mode={} status={}",root,value.id(),action,result.mode(),result.status());
        return result;
        }
    }
    public Models.Showtime initialize(long id,String operation,Long expected){
        claim(operation,"INITIALIZE",id,Map.of("version",expected==null?-1:expected));
        if(done(operation))return schedule.showtime(id);
        prepare(operation,()->{reserve(lock(id),operation,expected);return null;});
        try {
            Models.Showtime value=schedule.showtime(id);
            List<OrderContracts.SeatRef> seats=schedule.seats(value.hallId()).stream().map(s->new OrderContracts.SeatRef(s.seatId(),s.seatCode(),s.row(),s.number())).toList();
            exchange(operation,"freeze",value,List.of());
            var result=exchange(operation,"initialize",value,seats);
            if(result.seatCount()!=seats.size())conflict("订单座位初始化数量不匹配");
            transaction(()->{Models.Showtime current=lock(id);if(!done(operation)){
                version(current,value.version());
                db.update("UPDATE showtime SET initialization_mode=?,initialized_version=version,sale_status='NOT_OPEN',updated_at=CURRENT_TIMESTAMP WHERE id=?",result.mode(),id);success(operation);
            }return null;});
        }catch(Exception ex){pending(operation,ex);throw ex;}
        return schedule.showtime(id);
    }
    public Models.Showtime open(long id,String operation,Long expected){
        claim(operation,"OPEN",id,Map.of("version",expected==null?-1:expected));
        if(done(operation))return schedule.showtime(id);
        prepare(operation,()->{
            Models.Showtime value=lock(id);
            if(!owned(value,operation)){
                editable(value);version(value,expected);
                if(value.initializedVersion()!=value.version()||!("FORMAL".equals(value.initializationMode())||(allowMock&&"MOCK".equals(value.initializationMode()))))conflict("未完成有效座位初始化，不得开售");
                reserve(value,operation,expected);
                db.update("UPDATE showtime SET initialized_version=version WHERE id=?",id);
            }
            return null;
        });
        try {
            Models.Showtime value=schedule.showtime(id);
            if(!value.saleCutoff().isAfter(rules.now())||!"ACTIVE".equals(schedule.movie(value.movieId()).status()))conflict("已到停售时间或电影已下架");
            exchange(operation,"unfreeze",value,List.of());
            transaction(()->{Models.Showtime current=lock(id);if(!done(operation)){
                version(current,value.version());
                if(!current.saleCutoff().isAfter(rules.now()))conflict("已到停售时间");
                db.update("UPDATE showtime SET sale_status='OPEN',updated_at=CURRENT_TIMESTAMP WHERE id=?",id);success(operation);
            }return null;});
        }catch(Exception ex){pending(operation,ex);throw ex;}
        return schedule.showtime(id);
    }
    public Models.Showtime update(long id,Models.ShowtimeInput input,String operation,Long expected){
        claim(operation,"UPDATE",id,Map.of("input",input,"version",expected==null?-1:expected));
        if(done(operation))return schedule.showtime(id);
        prepare(operation,()->{reserve(lock(id),operation,expected);return null;});
        try {
            Models.Showtime frozen=schedule.showtime(id);
            var result=exchange(operation,"freeze",frozen,List.of());
            if(result.pendingOrders()>0||result.paidOrders()>0)conflict("存在待支付或已支付订单，须取消退款后创建新场次");
            transaction(()->{
                long previousMovie=schedule.showtime(id).movieId();
                // Uniform ordering: sorted movie IDs -> target hall -> showtime. Unlist also takes movie before showtime.
                for(long movie:new java.util.TreeSet<>(java.util.List.of(previousMovie,input.movieId())))schedule.lockMovie(movie);
                schedule.lockHall(input.hallId());
                Models.Showtime current=lock(id);if(done(operation))return null;version(current,frozen.version());editable(current);
                schedule.applyUpdateUnderLock(id,input);
                db.update("UPDATE showtime SET initialization_mode='NONE',initialized_version=-1,updated_at=CURRENT_TIMESTAMP WHERE id=?",id);return null;
            });
            if(done(operation))return schedule.showtime(id);
            Models.Showtime changed=schedule.showtime(id);
            var seats=schedule.seats(changed.hallId()).stream().map(s->new OrderContracts.SeatRef(s.seatId(),s.seatCode(),s.row(),s.number())).toList();
            var initialized=exchange(operation,"initialize",changed,seats);
            if(initialized.seatCount()!=seats.size())conflict("修改后座位初始化数量不匹配");
            Models.Showtime previous=decode(stored(operation,id,"previous"),Models.Showtime.class);
            boolean restore="OPEN".equals(previous.saleStatus())&&changed.saleCutoff().isAfter(rules.now());
            if(restore)exchange(operation,"unfreeze",changed,List.of());
            transaction(()->{Models.Showtime current=lock(id);if(!done(operation)){
                version(current,changed.version());editable(current);
                db.update("UPDATE showtime SET initialization_mode=?,initialized_version=version,sale_status=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",initialized.mode(),restore?"OPEN":"NOT_OPEN",id);success(operation);
            }return null;});
        }catch(Exception ex){pending(operation,ex);throw ex;}
        return schedule.showtime(id);
    }
    private void markCancelling(long id,String operation){
        Models.Showtime value=lock(id);
        if("CANCELLED".equals(value.status())||"FINISHED".equals(value.status())||!value.startTime().isAfter(rules.now()))return;
        db.update("INSERT INTO operation_target(operation_id,showtime_id) VALUES(?,?) ON DUPLICATE KEY UPDATE showtime_id=showtime_id",operation,id);
        if(!"CANCELLING".equals(value.status())){
            if(value.operationId()!=null&&!operation.equals(value.operationId()))
                db.update("UPDATE business_operation SET status='SUPERSEDED',error='已由取消流程取代',updated_at=CURRENT_TIMESTAMP WHERE operation_id=? AND kind IN ('UPDATE','INITIALIZE','OPEN') AND status='PENDING'",value.operationId());
            db.update("UPDATE showtime SET status='CANCELLING',sale_status='CLOSED',version=version+1,operation_id=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",operation,id);
        }
    }
    public Models.Showtime cancel(long id,String operation,Long expected){
        claim(operation,"CANCEL",id,Map.of("version",expected==null?-1:expected));
        if(done(operation))return schedule.showtime(id);
        prepare(operation,()->{Models.Showtime value=lock(id);if(!"CANCELLING".equals(value.status()))version(value,expected);
            boolean accepted="CANCELLING".equals(value.status())&&db.queryForObject("SELECT COUNT(*) FROM operation_target WHERE operation_id=? AND showtime_id=?",Integer.class,operation,id)>0;
            if(!accepted&&!"CANCELLED".equals(value.status())&&(!value.startTime().isAfter(rules.now())||"FINISHED".equals(value.status())))conflict("已开场或已结束场次不能取消");
            markCancelling(id,operation);return null;});
        resume(operation);return schedule.showtime(id);
    }
    public Models.Movie unlist(long movieId,String operation){
        claim(operation,"UNLIST",movieId,Map.of("movieId",movieId));
        if(done(operation))return schedule.movie(movieId);
        prepare(operation,()->{
            schedule.movie(movieId);
            db.queryForObject("SELECT id FROM movie WHERE id=? FOR UPDATE",Long.class,movieId);
            db.update("UPDATE movie SET status='INACTIVE' WHERE id=?",movieId);
            List<Long> targets=db.query("SELECT id FROM showtime WHERE movie_id=? AND status IN ('SCHEDULED','CANCELLING') AND start_time>? ORDER BY id",(r,n)->r.getLong(1),movieId,rules.now());
            for(long id:targets)markCancelling(id,operation);
            return null;
        });
        resume(operation);return schedule.movie(movieId);
    }
    public Map<String,Object> resume(String operation){
        validateOperation(operation);
        List<Map<String,Object>> found=db.queryForList("SELECT * FROM business_operation WHERE operation_id=?",operation);
        if(found.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"操作不存在");
        Map<String,Object> op=found.get(0);
        if(!List.of("CANCEL","UNLIST").contains(op.get("kind")))conflict("仅取消/下架操作支持补偿重试");
        if("SUCCEEDED".equals(op.get("status")))return progress(operation);
        if(List.of("REJECTED","SUPERSEDED").contains(op.get("status")))conflict("操作已拒绝或被取代，不能标为补偿成功");
        List<Long> targets=db.query("SELECT showtime_id FROM operation_target WHERE operation_id=? ORDER BY showtime_id",(r,n)->r.getLong(1),operation);
        for(long id:targets){
            Models.Showtime value=schedule.showtime(id);
            if(!"CANCELLING".equals(value.status()))continue;
            String owner=value.operationId();
            try{
                exchange(owner,"freeze",value,List.of());
                exchange(owner,"cancel",value,List.of());
                transaction(()->{Models.Showtime current=lock(id);
                    if("CANCELLING".equals(current.status())&&owned(current,owner)&&current.version()==value.version())
                        db.update("UPDATE showtime SET status='CANCELLED',sale_status='CLOSED',version=version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?",id);
                    return null;
                });
            }catch(Exception ex){
                if("MANUAL_REVIEW".equals(db.queryForObject("SELECT status FROM business_operation WHERE operation_id=?",String.class,owner)))
                    db.update("UPDATE business_operation SET status='MANUAL_REVIEW',error='关联取消操作需人工核对' WHERE operation_id=? AND status<>'SUCCEEDED'",operation);
                else {pending(owner,ex);if(!owner.equals(operation))pending(operation,ex);}
            }
        }
        int unfinished=db.queryForObject("SELECT COUNT(*) FROM operation_target t JOIN showtime s ON s.id=t.showtime_id WHERE t.operation_id=? AND s.status<>'CANCELLED'",Integer.class,operation);
        if(unfinished==0)success(operation);
        return progress(operation);
    }
    public Map<String,Object> progress(String operation){
        validateOperation(operation);
        List<Map<String,Object>> rows=db.queryForList("SELECT operation_id,kind,target_id,status,error,created_at,updated_at FROM business_operation WHERE operation_id=?",operation);
        if(rows.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"操作不存在");
        var row=rows.get(0);var out=new LinkedHashMap<String,Object>();
        out.put("operationId",row.get("operation_id"));out.put("kind",row.get("kind"));out.put("targetId",row.get("target_id"));out.put("status",row.get("status"));out.put("error",row.get("error"));
        out.put("createdAt",String.valueOf(row.get("created_at")).replace(' ','T'));out.put("updatedAt",String.valueOf(row.get("updated_at")).replace(' ','T'));
        out.put("targets",db.query("SELECT s.id,s.status,s.sale_status,s.version,s.operation_id FROM operation_target t JOIN showtime s ON s.id=t.showtime_id WHERE t.operation_id=? ORDER BY s.id",(r,n)->Map.of("showtimeId",r.getLong(1),"status",r.getString(2),"saleStatus",r.getString(3),"version",r.getLong(4),"operationId",r.getString(5)),operation));
        out.put("phases",db.query("SELECT showtime_id,phase,response FROM operation_result WHERE operation_id=? AND phase<>'previous' ORDER BY showtime_id,phase",(r,n)->Map.of("showtimeId",r.getLong(1),"phase",r.getString(2),"response",decode(r.getString(3),Object.class)),operation));
        return out;
    }
    private void validateOperation(String id){
        if(id==null||!id.matches("[A-Za-z0-9_-]{8,64}"))throw new ApiException(HttpStatus.BAD_REQUEST,"operationId应为8-64位字母数字下划线或短横线");
    }
    public List<String> pendingCancellations(){return db.query("SELECT DISTINCT o.operation_id FROM business_operation o JOIN operation_target t ON t.operation_id=o.operation_id JOIN showtime s ON s.id=t.showtime_id WHERE o.kind IN ('CANCEL','UNLIST') AND o.status='PENDING' AND s.status='CANCELLING' AND o.updated_at<=? ORDER BY o.operation_id LIMIT 100",(r,n)->r.getString(1),rules.now().minusSeconds(Math.max(0,retryAge)));}
}
