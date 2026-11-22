package cl.duoc.andesstay.report.kafka.consumer;

import cl.duoc.andesstay.report.exception.NonRecoverableMessageException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Convierte el texto JSON que llega desde Kafka al objeto Java.
 *
 * Si el JSON viene malo, reintentar no sirve: se lanza
 * NonRecoverableMessageException y el mensaje va directo al DLT.
 */
@Component
public class KafkaJsonReader {

    private final JsonMapper jsonMapper;

    public KafkaJsonReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public <T> T read(String json, TypeReference<T> type) {
        if (json == null || json.isBlank()) {
            throw new NonRecoverableMessageException("El mensaje de Kafka viene vacío");
        }

        try {
            return jsonMapper.readValue(json, type);
        } catch (JacksonException exception) {
            throw new NonRecoverableMessageException("JSON inválido en Kafka: " + exception.getMessage());
        }
    }
}
