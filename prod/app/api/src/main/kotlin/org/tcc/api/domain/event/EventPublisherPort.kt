package org.tcc.api.domain.event

interface WeighInOutcomePublisherPort {
    fun publishProfiled(event: MeasurementRecordedEvent)
    fun publishFailed(event: MeasurementFailedEvent)
}

interface LiveEventPublisherPort {
    fun publishMeasurementRecorded(event: MeasurementRecordedEvent)
    fun publishMeasurementFailed(event: MeasurementFailedEvent)
}
