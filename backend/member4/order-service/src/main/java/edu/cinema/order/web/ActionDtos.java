package edu.cinema.order.web;

import java.math.BigDecimal;
import java.util.List;

/** 成员3 订单动作契约 DTO（OrderContracts.Command / Result）。 */
public final class ActionDtos {

    private ActionDtos() {
    }

    public record SeatRef(long seatId, String seatCode, int row, int number) {
    }

    public record ActionCommand(String operationId, int version, String reason, List<SeatRef> seats) {
    }

    public record ActionResult(
            String operationId,
            int version,
            String mode,
            String status,
            long seatCount,
            long pendingOrders,
            long paidOrders,
            long cancelledOrders,
            long refundedOrders,
            long voidedTickets,
            List<String> anomalies,
            BigDecimal refundedAmount) {

        public static ActionResult succeeded(String operationId, int version, String mode,
                                             long seatCount, long pendingOrders, long paidOrders,
                                             long cancelledOrders, long refundedOrders,
                                             long voidedTickets, List<String> anomalies,
                                             BigDecimal refundedAmount) {
            return new ActionResult(operationId, version, mode,
                    anomalies == null || anomalies.isEmpty() ? "SUCCEEDED" : "MANUAL_REVIEW",
                    seatCount, pendingOrders, paidOrders, cancelledOrders,
                    refundedOrders, voidedTickets,
                    anomalies == null ? List.of() : anomalies, refundedAmount);
        }
    }
}
