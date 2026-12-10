package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.HealthStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class IncidentClassifierTest {

    @Test
    fun `not every failure is critical`() {
        assertEquals(DiagnosticSeverity.CRITICAL, IncidentClassifier.defaultSeverity("module-load"))
        assertEquals(DiagnosticSeverity.ERROR, IncidentClassifier.defaultSeverity("module-enable"))
        assertEquals(DiagnosticSeverity.ERROR, IncidentClassifier.defaultSeverity("task"))
        assertEquals(DiagnosticSeverity.WARNING, IncidentClassifier.defaultSeverity("timeout"))
    }

    @Test
    fun `health thresholds distinguish degradation from failure`() {
        assertEquals(HealthStatus.HEALTHY, IncidentClassifier.healthForFailures(0, 3, false))
        assertEquals(HealthStatus.DEGRADED, IncidentClassifier.healthForFailures(1, 3, false))
        assertEquals(HealthStatus.UNHEALTHY, IncidentClassifier.healthForFailures(3, 3, false))
        assertEquals(HealthStatus.FAILED, IncidentClassifier.healthForFailures(1, 3, true))
    }
}
