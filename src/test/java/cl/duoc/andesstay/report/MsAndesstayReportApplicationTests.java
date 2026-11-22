package cl.duoc.andesstay.report;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Verifica que el contexto completo (JPA, seguridad, RabbitMQ y Kafka) arranca.
 * Los listeners no se inician para no requerir RabbitMQ ni Kafka en la prueba.
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.kafka.listener.auto-startup=false",
        "spring.datasource.url=jdbc:h2:mem:contexttest;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
class MsAndesstayReportApplicationTests {

    @Test
    void contextLoads() {
    }
}
