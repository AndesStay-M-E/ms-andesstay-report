package cl.duoc.andesstay.report.kpi.dto;

/**
 * Unidad (alojamiento) y cuántas reservas se crearon para ella en el rango.
 * El nombre lo pone el frontend con el catálogo.
 */
public record TopUnitResponse(
        Long accommodationId,
        long reservations
) {
}
