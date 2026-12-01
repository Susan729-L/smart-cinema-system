package edu.cinema.checkin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.checkin.messaging.OutboxRelayPublisher;
import edu.cinema.checkin.model.OutboxEvent;
import edu.cinema.checkin.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.core.MessagePostProcessor;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OutboxRelayTest {
    @Test void confirmedCheckinEventHasConsumerEnvelopeAndOrderEventsRemainOwnedByMember4() throws Exception {
        var repo=mock(OutboxEventRepository.class);var rabbit=mock(RabbitTemplate.class);
        var own=new OutboxEvent("evt1","ticket:1","TICKET_CHECKED_IN","{\"ticketId\":1}");
        var peer=new OutboxEvent("evt2","O123","OrderPaid","{}");
        when(repo.findByStatusOrderByCreatedAtAsc("PENDING")).thenReturn(List.of(own,peer));
        doAnswer(call->{
            String body=call.getArgument(2);
            var root=new ObjectMapper().readTree(body);
            assertThat(root.path("eventType").asText()).isEqualTo("TICKET_CHECKED_IN");
            assertThat(root.path("payload").path("ticketId").asInt()).isEqualTo(1);
            CorrelationData confirm=call.getArgument(4);confirm.getFuture().complete(new CorrelationData.Confirm(true,null));return null;
        }).when(rabbit).convertAndSend(eq("cinema.topic"),eq("ticket.checked_in"),any(Object.class),any(MessagePostProcessor.class),any(CorrelationData.class));
        new OutboxRelayPublisher(repo,rabbit,"cinema.topic",new ObjectMapper()).publishPending();
        assertThat(own.status).isEqualTo("SENT");assertThat(own.sentAt).isNotNull();
        assertThat(peer.status).isEqualTo("PENDING");
        verify(rabbit,times(1)).convertAndSend(anyString(),anyString(),any(Object.class),any(MessagePostProcessor.class),any(CorrelationData.class));
    }
    @Test void nackKeepsRowPendingForRetry() {
        var repo=mock(OutboxEventRepository.class);var rabbit=mock(RabbitTemplate.class);
        var own=new OutboxEvent("evt1","ticket:1","TICKET_CHECKED_IN","{\"ticketId\":1}");
        when(repo.findByStatusOrderByCreatedAtAsc("PENDING")).thenReturn(List.of(own));
        doAnswer(call->{CorrelationData confirm=call.getArgument(4);confirm.getFuture().complete(new CorrelationData.Confirm(false,"nack"));return null;})
                .when(rabbit).convertAndSend(anyString(),anyString(),any(Object.class),any(MessagePostProcessor.class),any(CorrelationData.class));
        new OutboxRelayPublisher(repo,rabbit,"cinema.topic",new ObjectMapper()).publishPending();
        assertThat(own.status).isEqualTo("PENDING");assertThat(own.sentAt).isNull();
    }
}
