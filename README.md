# ms-andesstay-report

Microservicio de reportería (puerto **8084**). Hace dos cosas:

1. **RabbitMQ**: consume los comandos de la cola `q.cmd.voucher` y genera el **voucher** (al confirmar)
   y la **boleta** (al hacer checkout).
2. **Kafka**: lee los tópicos `reservations.events` y `audit.timeline` para armar el
   **panel de KPIs en tiempo real** (reservas por hora, tiempo de ciclo, ocupación activa, unidades más
   demandadas y última actividad), sin llamar nunca al microservicio de reservas.

## RabbitMQ (vouchers y boletas)

| Elemento | Valor |
|---|---|
| Cola | `q.cmd.voucher` |
| Llega por `cmd.direct` | routing key `voucher.gen` → `RESERVATION_VOUCHER` (código `VCH-...`) |
| Llega por `cmd.topic` | patrón `voucher.*` (ej. `voucher.boleta`) → `BOLETA` (código `BOL-...`) |
| DLQ | `q.cmd.voucher.dlq` (vía exchange `cmd.dead.dlx`) |

- **ACK manual**, **prefetch 1**, 1 consumidor y **espera visible** de `RABBIT_PROCESSING_DELAY_MS` (10 s)
  antes de procesar, para verlo como Unacked / Ready en la consola de RabbitMQ.
- Error no recuperable → DLQ; recuperable → hasta 3 intentos y luego DLQ; JSON inválido → DLQ.
- **Lector de la DLQ** (`DeadLetterListener`): lee la DLQ y registra en el log cada mensaje no entregado
  (`DLQ mensaje no entregado dlq=... colaOrigen=... motivo=rejected vecesMuerto=... cuerpo=...`, sacado del
  header `x-death`). Lo deja visible `DLQ_HOLD_MS` (15 s) en la DLQ antes del ACK.
  Con `DLQ_LOGGER_ENABLED=false` no se inicia y los mensajes se quedan acumulados en la DLQ.
- Código del documento: `<VCH|BOL>-<reserva con 6 dígitos>-<fecha yyyyMMdd>-<4 caracteres>`,
  por ejemplo `BOL-000012-20261015-9C1E`. Un mensaje repetido (mismo `eventId`) no genera otro documento.

## Kafka (KPIs por streaming)

| Listener | Tópico | Consumer group | Guarda en |
|---|---|---|---|
| `ReservationEventsListener` | `reservations.events` | `andesstay-report-kpis` | `reservation_event_log` |
| `AuditTimelineListener` | `audit.timeline` | `andesstay-report-activity` | `activity_log` |

- `concurrency: 3` → 3 consumidores por grupo, **uno por partición**.
- `auto-offset-reset: earliest`: un grupo nuevo lee el tópico desde el principio (replay de los últimos 7 días).
- Errores: 2 reintentos cada 2 s y después el mensaje va al **DLT** `<tópico>.report.DLT`
  (`reservations.events.report.DLT` o `audit.timeline.report.DLT`). Un JSON inválido va directo al DLT.
- Idempotente: se guarda el `eventId`; si un evento llega dos veces no se cuenta doble.
- `KAFKA_PROCESSING_DELAY_MS` (0 por defecto) agrega un retardo por evento para mostrar el **lag** en Kafka UI.

### Cómo se calculan los KPIs

| KPI | Cálculo |
|---|---|
| Reservas por hora | eventos `CREADA` agrupados por hora (siempre 24 barras, últimas 24 h) |
| Tiempo de confirmación | promedio de minutos entre `CREADA` y `CONFIRMADA` |
| Tiempo de ciclo | promedio de minutos entre `CREADA` y `CHECKOUT` |
| Ocupación activa | reservas cuyo último estado es `EN_ESTADIA` |
| Check-in pendientes | reservas cuyo último estado es `CHECKIN_PENDIENTE` |
| Unidades más demandadas | alojamientos con más reservas creadas en el rango |

## API REST (JWT de Azure AD, rol ADMIN)

| Método | Ruta | Descripción |
|---|---|---|
| GET | `/api/reports/kpis?range=last24h` | Panel de KPIs (`last24h`, `last7d` o `last30d`) + estado del stream (eventos, última partición y offset) |
| GET | `/api/reports/top-units?range=last7d&limit=5` | Unidades más demandadas (máx. 50) |
| GET | `/api/reports/activity?limit=10` | Últimas acciones de `audit.timeline` (quién, qué, cuándo, desde dónde) |
| GET | `/api/reports/summary` | Totales de vouchers/boletas y documentos de los últimos 7 días |
| GET | `/api/reports/vouchers?reservationId=12` | Listar vouchers y boletas |
| GET | `/api/reports/vouchers/{code}` | Detalle (404 si no existe) |

Un rango desconocido o un límite fuera de rango responde **400**.

## Base de datos

- Perfil `local` (por defecto): H2 en `./data/report`.
- Perfil `cloud`: PostgreSQL (AWS RDS) con `DB_URL`, `DB_USERNAME` y `DB_PASSWORD`.

Tablas: `vouchers`, `reservation_event_log` y `activity_log`.

## Ejecutar

Con Docker desde `infra-andesstay-messaging` (`docker compose -f compose.local.yml up -d --build`).
Solo este servicio: `./mvnw spring-boot:run` con `RABBITMQ_PASSWORD` igual a la del `.env`.

| Variable | Por defecto |
|---|---|
| `PORT` | 8084 |
| `RABBITMQ_ADDRESSES` | `localhost:5672,localhost:5673` |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092,localhost:9093,localhost:9094` |
| `RABBIT_PROCESSING_DELAY_MS` | `10000` |
| `KAFKA_PROCESSING_DELAY_MS` | `0` |

## Pruebas

`./mvnw test` (en las pruebas de contexto los listeners de Kafka no se inician:
`spring.kafka.listener.auto-startup=false`).
