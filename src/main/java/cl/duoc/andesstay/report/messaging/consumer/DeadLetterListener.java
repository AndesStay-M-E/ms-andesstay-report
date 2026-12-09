package cl.duoc.andesstay.report.messaging.consumer;

import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Lee la DLQ (${andesstay.messaging.route.dead-letter-queue}) y deja en el
 * log cada mensaje que no se pudo entregar: cola de origen, motivo
 * (rejected / expired / maxlen), cuántas veces murió y su contenido.
 *
 * El mensaje se retiene unos segundos (dead-letter-log.hold-ms) antes del ACK
 * para que se alcance a ver en la consola de RabbitMQ dentro de la DLQ.
 *
 * Se apaga con DLQ_LOGGER_ENABLED=false (así los mensajes se acumulan en la DLQ).
 */
@Component
public class DeadLetterListener {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterListener.class);

    /** Máximo de caracteres del cuerpo que se escriben en el log. */
    private static final int MAX_BODY = 1000;

    private final long holdMs;

    public DeadLetterListener(
            @Value("${andesstay.messaging.dead-letter-log.hold-ms:15000}") long holdMs
    ) {
        this.holdMs = holdMs;
    }

    @RabbitListener(
            id = "report-dead-letter-listener",
            queues = "${andesstay.messaging.route.dead-letter-queue}",
            autoStartup = "${andesstay.messaging.dead-letter-log.enabled:true}"
    )
    public void onDeadLetter(Message message, Channel channel) {
        MessageProperties props = message.getMessageProperties();
        DeathInfo death = DeathInfo.from(props);

        log.error(
                "DLQ mensaje no entregado dlq={} colaOrigen={} motivo={} vecesMuerto={} messageId={} type={} cuerpo={}",
                props.getConsumerQueue(),
                death.queue(),
                death.reason(),
                death.count(),
                props.getMessageId(),
                props.getType(),
                body(message)
        );

        hold();

        try {
            channel.basicAck(props.getDeliveryTag(), false);
        } catch (IOException exception) {
            log.error("No se pudo hacer ACK en la DLQ: {}", exception.getMessage());
        }
    }

    private void hold() {
        if (holdMs <= 0) {
            return;
        }
        try {
            Thread.sleep(holdMs);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    static String body(Message message) {
        String text = new String(message.getBody(), StandardCharsets.UTF_8);
        return text.length() > MAX_BODY ? text.substring(0, MAX_BODY) + "..." : text;
    }

    /** Datos del header x-death que agrega RabbitMQ al pasar por el DLX. */
    record DeathInfo(String queue, String reason, long count) {

        @SuppressWarnings("unchecked")
        static DeathInfo from(MessageProperties props) {
            Object header = props.getHeaders().get("x-death");
            if (header instanceof List<?> deaths && !deaths.isEmpty()
                    && deaths.get(0) instanceof Map<?, ?> first) {
                Map<String, Object> death = (Map<String, Object>) first;
                Object count = death.get("count");
                return new DeathInfo(
                        String.valueOf(death.get("queue")),
                        String.valueOf(death.get("reason")),
                        count instanceof Number number ? number.longValue() : 1);
            }
            Object firstQueue = props.getHeaders().get("x-first-death-queue");
            Object firstReason = props.getHeaders().get("x-first-death-reason");
            return new DeathInfo(
                    firstQueue != null ? firstQueue.toString() : "desconocida",
                    firstReason != null ? firstReason.toString() : "desconocido",
                    1);
        }
    }
}
