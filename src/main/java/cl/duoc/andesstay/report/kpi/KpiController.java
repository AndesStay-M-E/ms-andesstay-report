package cl.duoc.andesstay.report.kpi;

import cl.duoc.andesstay.report.kpi.dto.ActivityResponse;
import cl.duoc.andesstay.report.kpi.dto.KpiResponse;
import cl.duoc.andesstay.report.kpi.dto.TopUnitResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Panel de KPIs alimentado por streaming (Kafka). Requiere rol ADMIN.
 *
 * GET /api/reports/kpis?range=last24h              reservas por hora, tiempo de ciclo, ocupación activa
 * GET /api/reports/top-units?range=last7d&limit=5  unidades más demandadas
 * GET /api/reports/activity?limit=10               últimas acciones (audit.timeline)
 */
@RestController
@RequestMapping("/api/reports")
public class KpiController {

    private final KpiService kpiService;

    public KpiController(KpiService kpiService) {
        this.kpiService = kpiService;
    }

    @GetMapping("/kpis")
    public KpiResponse kpis(
            @RequestParam(defaultValue = "last24h") String range
    ) {
        return kpiService.kpis(range);
    }

    @GetMapping("/top-units")
    public List<TopUnitResponse> topUnits(
            @RequestParam(defaultValue = "last7d") String range,
            @RequestParam(defaultValue = "5") int limit
    ) {
        return kpiService.topUnits(range, limit);
    }

    @GetMapping("/activity")
    public List<ActivityResponse> activity(
            @RequestParam(defaultValue = "10") int limit
    ) {
        return kpiService.latestActivity(limit);
    }
}
