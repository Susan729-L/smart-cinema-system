package cn.jjq.cinema.schedule.integration;
import java.util.List;
/** v1 draft shared contract; only FORMAL responses from the eventual real adapter count as formal integration. */
public final class OrderContracts {
    private OrderContracts(){}
    public record SeatRef(long seatId,String seatCode,int row,int number){}
    public record Command(String operationId,long version,String reason,List<SeatRef> seats){}
    public record Result(String operationId,long version,String mode,String status,int seatCount,
                         int pendingOrders,int paidOrders,int cancelledOrders,int refundedOrders,int voidedTickets,List<String> anomalies,java.math.BigDecimal refundedAmount) {
        public Result(String operationId,long version,String mode,String status,int seatCount,int pendingOrders,int paidOrders,int cancelledOrders,int refundedOrders,int voidedTickets,List<String> anomalies){
            this(operationId,version,mode,status,seatCount,pendingOrders,paidOrders,cancelledOrders,refundedOrders,voidedTickets,anomalies,java.math.BigDecimal.ZERO);
        }
        public boolean complete(){return "SUCCEEDED".equals(status)&&anomalies!=null&&anomalies.isEmpty();}
    }
}
