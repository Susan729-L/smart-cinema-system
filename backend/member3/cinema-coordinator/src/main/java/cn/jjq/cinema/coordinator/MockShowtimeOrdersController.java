package cn.jjq.cinema.coordinator;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import java.util.*;

/** In-memory course simulator only. No real orders, payments, refunds, Redis locks or ticket system. */
@Profile("mock-orders") @RestController
public class MockShowtimeOrdersController {
    public record Command(String operationId,long version,String reason,List<Map<String,Object>> seats){}
    public record Result(String operationId,long version,String mode,String status,int seatCount,int pendingOrders,
                         int paidOrders,int cancelledOrders,int refundedOrders,int voidedTickets,List<String> anomalies,java.math.BigDecimal refundedAmount){}
    private static class State {
        long version=-1; boolean frozen=true; Set<Long> seats=new TreeSet<>();
        List<String> orders=new ArrayList<>(); java.math.BigDecimal paidAmount=new java.math.BigDecimal("35.00"),refundedTotal=java.math.BigDecimal.ZERO; int refundEffects,cancelEffects,voidEffects,failCancel;
    }
    private final Map<Long,State> states=new HashMap<>();
    private final Map<String,Result> receipts=new HashMap<>();
    private final Map<String,String> fingerprints=new HashMap<>();
    @Value("${ORDER_SERVICE_BEARER_TOKEN:}") private String token="";
    private void auth(String header){if(!token.isBlank()&&!java.security.MessageDigest.isEqual(("Bearer "+token).getBytes(java.nio.charset.StandardCharsets.UTF_8),header.getBytes(java.nio.charset.StandardCharsets.UTF_8)))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);}
    @PostMapping("/internal/orders/showtimes/{id}/{action}")
    public synchronized Result action(@PathVariable long id,@PathVariable String action,@RequestBody Command command,
            @RequestHeader(value="Authorization",defaultValue="") String authorization){
        auth(authorization);
        if(id<1||command.operationId()==null||!command.operationId().matches("[A-Za-z0-9_-]{8,128}")||command.version()<0||!List.of("initialize","freeze","cancel","unfreeze").contains(action))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        org.slf4j.LoggerFactory.getLogger(getClass()).info("mock_order_phase operationId={} showtimeId={} phase={}",command.operationId(),id,action);
        String fingerprint=id+":"+action+":"+command.version()+":"+String.valueOf(command.seats());
        if(fingerprints.containsKey(command.operationId())&&!fingerprint.equals(fingerprints.get(command.operationId())))throw new ResponseStatusException(HttpStatus.CONFLICT,"operationId reused");
        if(receipts.containsKey(command.operationId()))return receipts.get(command.operationId());
        State state=states.computeIfAbsent(id,key->new State());
        if(command.version()<state.version)throw new ResponseStatusException(HttpStatus.CONFLICT,"stale version");
        if("freeze".equals(action)){state.version=command.version();state.frozen=true;}
        if("initialize".equals(action)){
            if(!state.frozen)throw new ResponseStatusException(HttpStatus.CONFLICT,"freeze before reinitialize");
            Set<Long> seats=new TreeSet<>();
            if(command.seats()==null||command.seats().isEmpty()||command.seats().size()>10000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            for(var seat:command.seats()){long seatId=((Number)seat.get("seatId")).longValue();if(seatId<1||!seats.add(seatId))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"invalid/duplicate stable seat");}
            if(state.orders.stream().anyMatch(o->List.of("PENDING","PAID","REDEEMED").contains(o))&&!state.seats.equals(seats))throw new ResponseStatusException(HttpStatus.CONFLICT,"orders reference original seats");
            state.seats=seats;state.version=command.version();
        }
        if("unfreeze".equals(action)){
            if(state.seats.isEmpty())throw new ResponseStatusException(HttpStatus.CONFLICT,"seats not initialized");
            state.version=command.version();state.frozen=false;
        }
        int cancelled=0,refunded=0,voided=0;List<String> anomalies=new ArrayList<>();String status="SUCCEEDED";
        if("cancel".equals(action)){
            if(!state.frozen||state.version!=command.version())throw new ResponseStatusException(HttpStatus.CONFLICT,"must freeze exact version first");
            if(state.failCancel>0){state.failCancel--;throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"injected pre-commit failure");}
            for(int i=0;i<state.orders.size();i++)if("REDEEMED".equals(state.orders.get(i)))anomalies.add("REDEEMED-order-"+i);
            if(!anomalies.isEmpty())status="MANUAL_REVIEW";
            else for(int i=0;i<state.orders.size();i++){
                String order=state.orders.get(i);
                if("PENDING".equals(order)){state.orders.set(i,"CANCELLED");cancelled++;state.cancelEffects++;}
                if("PAID".equals(order)){state.orders.set(i,"REFUNDED");refunded++;voided++;state.refundEffects++;state.voidEffects++;state.refundedTotal=state.refundedTotal.add(state.paidAmount);}
            }
        }
        int pending=(int)state.orders.stream().filter("PENDING"::equals).count();
        int paid=(int)state.orders.stream().filter(o->List.of("PAID","REDEEMED").contains(o)).count();
        var result=new Result(command.operationId(),command.version(),"MOCK",status,state.seats.size(),pending,paid,cancelled,refunded,voided,List.copyOf(anomalies),state.paidAmount.multiply(java.math.BigDecimal.valueOf(refunded)));
        if("SUCCEEDED".equals(status)){fingerprints.put(command.operationId(),fingerprint);receipts.put(command.operationId(),result);}
        return result;
    }
    @GetMapping("/internal/orders/operations/{operation}")
    public synchronized Result progress(@PathVariable String operation,@RequestHeader(value="Authorization",defaultValue="") String header){auth(header);var result=receipts.get(operation);if(result==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return result;}
    @PostMapping("/demo/mock-orders/showtimes/{id}/fixtures")
    public synchronized Map<String,Object> fixtures(@PathVariable long id,@RequestBody Map<String,Object> body){
        State state=states.computeIfAbsent(id,key->new State());
        String scenario=String.valueOf(body.getOrDefault("scenario","empty"));
        if(!List.of("empty","orders","redeemed").contains(scenario))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(state.refundEffects>0||state.cancelEffects>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"cannot reset already processed mock business effects");
        state.orders=new ArrayList<>("empty".equals(scenario)?List.of():"redeemed".equals(scenario)?List.of("PENDING","PAID","REDEEMED"):List.of("PENDING","PAID","CANCELLED","REFUNDED"));
        state.paidAmount=new java.math.BigDecimal(String.valueOf(body.getOrDefault("paidAmount","35.00")));
        if(state.paidAmount.signum()<0||state.paidAmount.scale()>2)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        state.failCancel=((Number)body.getOrDefault("failCancel",0)).intValue();
        return state(id);
    }
    @GetMapping("/demo/mock-orders/showtimes/{id}")
    public synchronized Map<String,Object> state(@PathVariable long id){
        State s=states.computeIfAbsent(id,key->new State());
        var out=new LinkedHashMap<String,Object>();out.put("version",s.version);out.put("frozen",s.frozen);out.put("seatIds",s.seats);out.put("orders",s.orders);
        out.put("refundEffects",s.refundEffects);out.put("cancelEffects",s.cancelEffects);out.put("voidEffects",s.voidEffects);out.put("refundedTotal",s.refundedTotal);out.put("failCancel",s.failCancel);out.put("mode","MOCK-only-volatile");
        var details=new ArrayList<Map<String,Object>>();
        for(int i=0;i<s.orders.size();i++){
            String status=s.orders.get(i);boolean paid=List.of("PAID","REFUNDED","REDEEMED").contains(status);
            details.add(Map.of("orderId","mock-"+id+"-"+i,"status",status,"paidAmount",paid?s.paidAmount:java.math.BigDecimal.ZERO,
                "refundedAmount","REFUNDED".equals(status)?s.paidAmount:java.math.BigDecimal.ZERO,
                "ticketStatus","REFUNDED".equals(status)?"VOID":"REDEEMED".equals(status)?"USED":"PAID".equals(status)?"VALID":"NONE",
                "seatStatus",List.of("CANCELLED","REFUNDED").contains(status)?"AVAILABLE":"PENDING".equals(status)?"HELD":"SOLD"));
        }
        out.put("orderDetails",details);return out;
    }
}
