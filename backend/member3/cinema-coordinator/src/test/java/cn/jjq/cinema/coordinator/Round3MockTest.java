package cn.jjq.cinema.coordinator;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class Round3MockTest {
    MockShowtimeOrdersController.Command command(String id,long version){return new MockShowtimeOrdersController.Command(id,version,"test",List.of(Map.of("seatId",1,"seatCode","1-1","row",1,"number",1)));}
    @Test void initializationFreezeRefundAndReplayHaveRealComputedEffects(){
        var mock=new MockShowtimeOrdersController();
        assertThrows(Exception.class,()->mock.action(1,"unfreeze",command("not-initialized",0),""));
        mock.action(1,"initialize",command("initialize-seats",1),"");mock.action(1,"unfreeze",command("open-sales-v1",1),"");
        mock.fixtures(1,Map.of("scenario","orders","paidAmount","42.50"));
        var freeze=mock.action(1,"freeze",command("freeze-sales-v2",2),"");assertEquals(1,freeze.pendingOrders());assertEquals(1,freeze.paidOrders());
        var cancel=mock.action(1,"cancel",command("cancel-refund-v2",2),"");
        assertEquals(1,cancel.cancelledOrders());assertEquals(1,cancel.refundedOrders());assertEquals(1,cancel.voidedTickets());assertEquals(new java.math.BigDecimal("42.50"),cancel.refundedAmount());
        assertEquals(cancel,mock.action(1,"cancel",command("cancel-refund-v2",2),""));
        assertEquals(1,mock.state(1).get("refundEffects"));assertEquals(cancel,mock.progress("cancel-refund-v2",""));
    }
    @Test void injectedFailureDoesNotPretendRefundAndRedeemedIsAnomaly(){
        var mock=new MockShowtimeOrdersController();mock.fixtures(2,Map.of("scenario","orders","failCancel",1));
        mock.action(2,"freeze",command("freeze-fail-v1",1),"");
        assertThrows(Exception.class,()->mock.action(2,"cancel",command("cancel-fail-v1",1),""));assertEquals(0,mock.state(2).get("refundEffects"));
        assertEquals("SUCCEEDED",mock.action(2,"cancel",command("cancel-fail-v1",1),"").status());
        mock.fixtures(3,Map.of("scenario","redeemed"));mock.action(3,"freeze",command("freeze-review-v1",1),"");
        var review=mock.action(3,"cancel",command("cancel-review-v1",1),"");assertFalse(review.anomalies().isEmpty());assertEquals("MANUAL_REVIEW",review.status());assertEquals(0,mock.state(3).get("refundEffects"));
    }
}
