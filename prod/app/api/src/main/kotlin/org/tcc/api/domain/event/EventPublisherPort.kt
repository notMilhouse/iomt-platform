package org.tcc.api.domain.event

interface WeighInOutcomePublisherPort {
    fun publishProfiled(event: MeasurementRecordedEvent)
    fun publishFailed(event: MeasurementFailedEvent)
    fun publishIomtProfiled(event: IomtTelemetryRecordedEvent) {}
    fun publishIomtFailed(event: IomtTelemetryFailedEvent) {}
}

interface LiveEventPublisherPort {
    fun publishMeasurementRecorded(event: MeasurementRecordedEvent)
    fun publishMeasurementFailed(event: MeasurementFailedEvent)
    fun publishMeasurementUnassigned(event: UnassignedMeasurementEvent) {}
    fun publishDeviceStatus(event: DeviceStatusEvent) {}
    fun publishIomtTelemetryRecorded(event: IomtTelemetryRecordedEvent) {}
}
