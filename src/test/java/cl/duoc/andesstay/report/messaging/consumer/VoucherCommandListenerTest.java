package cl.duoc.andesstay.report.messaging.consumer;

import cl.duoc.andesstay.report.exception.NonRecoverableMessageException;
import cl.duoc.andesstay.report.exception.RecoverableMessageException;
import cl.duoc.andesstay.report.messaging.config.MessagingProperties;
import cl.duoc.andesstay.report.messaging.model.MessageEnvelope;
import cl.duoc.andesstay.report.messaging.model.VoucherCommandPayload;
import cl.duoc.andesstay.report.messaging.support.MessageAcknowledger;
import cl.duoc.andesstay.report.voucher.VoucherService;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Instant;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Prueba la política de ACK / reintento / DLQ sin necesitar RabbitMQ.
 */
class VoucherCommandListenerTest {

    private static final long DELIVERY_TAG = 7L;

    private VoucherService service;
    private RabbitTemplate rabbitTemplate;
    private Channel channel;
    private VoucherCommandListener listener;
    private MessageEnvelope<VoucherCommandPayload> envelope;

    @BeforeEach
    void setUp() {
        MessagingProperties properties = new MessagingProperties(
                new MessagingProperties.Exchanges("cmd.direct", "cmd.topic", "cmd.dead.dlx"),
                new MessagingProperties.Route("q.cmd.voucher", "voucher.gen", "voucher.*", "q.cmd.voucher.dlq"),
                new MessagingProperties.Retry(3),
                0L // sin retardo en las pruebas
        );

        service = mock(VoucherService.class);
        rabbitTemplate = mock(RabbitTemplate.class);
        channel = mock(Channel.class);

        listener = new VoucherCommandListener(
                service,
                new MessageAcknowledger(rabbitTemplate, properties)
        );

        envelope = new MessageEnvelope<>(
                "voucher.gen",
                UUID.randomUUID(),
                Instant.now(),
                "trace-1",
                "reservation-1",
                new VoucherCommandPayload(1L, "cliente@andesstay.cl", "RESERVATION_VOUCHER")
        );
    }

    @Test
    void procesamientoCorrectoHaceAck() throws Exception {
        listener.onVoucherMessage(envelope, message(0), channel);

        verify(channel).basicAck(DELIVERY_TAG, false);
        verify(channel, never()).basicNack(anyLong(), eq(false), eq(false));
    }

    @Test
    void errorNoRecuperableEnviaADlq() throws Exception {
        doThrow(new NonRecoverableMessageException("dato inválido"))
                .when(service).process(any());

        listener.onVoucherMessage(envelope, message(0), channel);

        verify(channel).basicNack(DELIVERY_TAG, false, false);
        verify(rabbitTemplate, never()).send(any(String.class), any(String.class), any(Message.class));
    }

    @Test
    void errorRecuperableSeReintenta() throws Exception {
        doThrow(new RecoverableMessageException("servicio caído"))
                .when(service).process(any());

        listener.onVoucherMessage(envelope, message(0), channel);

        verify(rabbitTemplate).send(eq(""), eq("q.cmd.voucher"), any(Message.class));
        verify(channel).basicAck(DELIVERY_TAG, false);
    }

    @Test
    void errorRecuperableSinIntentosRestantesVaADlq() throws Exception {
        doThrow(new RecoverableMessageException("servicio caído"))
                .when(service).process(any());

        // Ya lleva 2 reintentos: este es el intento 3 de 3.
        listener.onVoucherMessage(envelope, message(2), channel);

        verify(channel).basicNack(DELIVERY_TAG, false, false);
        verify(rabbitTemplate, never()).send(any(String.class), any(String.class), any(Message.class));
    }

    private Message message(int previousRetries) {
        MessageProperties properties = new MessageProperties();
        properties.setDeliveryTag(DELIVERY_TAG);
        if (previousRetries > 0) {
            properties.setHeader(MessageAcknowledger.RETRY_HEADER, previousRetries);
        }
        return new Message(new byte[0], properties);
    }
}
