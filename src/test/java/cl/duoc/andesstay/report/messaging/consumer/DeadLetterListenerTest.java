package cl.duoc.andesstay.report.messaging.consumer;

import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class DeadLetterListenerTest {

    @Test
    void registraElMensajeMuertoYHaceAck() throws Exception {
        MessageProperties props = new MessageProperties();
        props.setDeliveryTag(7L);
        props.setHeader("x-death", List.of(Map.of(
                "queue", "q.cmd.origen",
                "reason", "rejected",
                "count", 2L)));
        Message message = new Message("{\"bad\":true}".getBytes(StandardCharsets.UTF_8), props);
        Channel channel = mock(Channel.class);

        new DeadLetterListener(0).onDeadLetter(message, channel);

        verify(channel).basicAck(7L, false);
    }

    @Test
    void leeElHeaderXDeath() {
        MessageProperties props = new MessageProperties();
        props.setHeader("x-death", List.of(Map.of(
                "queue", "q.cmd.origen",
                "reason", "rejected",
                "count", 3L)));

        DeadLetterListener.DeathInfo info = DeadLetterListener.DeathInfo.from(props);

        assertThat(info.queue()).isEqualTo("q.cmd.origen");
        assertThat(info.reason()).isEqualTo("rejected");
        assertThat(info.count()).isEqualTo(3);
    }

    @Test
    void sinHeaderXDeathUsaValoresPorDefecto() {
        DeadLetterListener.DeathInfo info = DeadLetterListener.DeathInfo.from(new MessageProperties());

        assertThat(info.queue()).isEqualTo("desconocida");
        assertThat(info.count()).isEqualTo(1);
    }

    @Test
    void recortaCuerposLargos() {
        Message message = new Message("x".repeat(5000).getBytes(StandardCharsets.UTF_8), new MessageProperties());

        assertThat(DeadLetterListener.body(message)).hasSize(1003).endsWith("...");
    }
}
