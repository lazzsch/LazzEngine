package net.lazz.core.services.diagnostics

/** Marker attached as a suppressed exception after diagnostics already captured a failure. */
class DiagnosticCaptureMarker : RuntimeException("diagnostics already captured this failure") {
    override fun fillInStackTrace(): Throwable = this
}
