package com.example.domain.analytics

import com.example.domain.model.NightSummary
import com.example.domain.model.OscarValidationMetric

/**
 * Compares recorded therapy metrics against authoritative ResMed AirSense 11
 * SD-card / OSCAR reference values with explicit clinical acceptance tolerances.
 * Unavailable fields remain NULL (never coerced to 0.0).
 */
object OscarValidator {

    data class OscarReferenceValues(
        val usageHours: Double,
        val ahi: Double,
        val oai: Double,
        val cai: Double,
        val hi: Double,
        val pressureMedian: Double,
        val pressure95: Double,
        val leak95: Double,
    )

    data class ValidationReport(
        val therapyDate: String,
        val metrics: List<OscarValidationMetric>,
        val allWithinTolerance: Boolean
    )

    fun compareAgainstOscar(
        summary: NightSummary,
        oscar: OscarReferenceValues
    ): ValidationReport {
        val metrics = listOf(
            OscarValidationMetric("Session Duration", summary.usageHours, oscar.usageHours, "hrs", 0.05),
            OscarValidationMetric("Total AHI", summary.ahi, oscar.ahi, "ev/h", 0.5),
            OscarValidationMetric("Obstructive AI (OAI)", summary.oai, oscar.oai, "ev/h", 0.4),
            OscarValidationMetric("Central AI (CAI)", summary.cai, oscar.cai, "ev/h", 0.4),
            OscarValidationMetric("Hypopnea Index (HI)", summary.hi, oscar.hi, "ev/h", 0.4),
            OscarValidationMetric("Median Pressure", summary.pressureMedian, oscar.pressureMedian, "cmH₂O", 0.2),
            OscarValidationMetric("95th% Pressure", summary.pressure95, oscar.pressure95, "cmH₂O", 0.2),
            OscarValidationMetric("95th% Leak", summary.leak95, oscar.leak95, "L/min", 2.0)
        )
        return ValidationReport(
            therapyDate = summary.therapyDate,
            metrics = metrics,
            allWithinTolerance = metrics.all { it.withinTolerance }
        )
    }
}
