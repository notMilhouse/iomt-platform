package org.tcc.api.domain.identity

import org.tcc.api.domain.event.WeighInFailureReason
import java.util.UUID

data class IdentityAssertion(
    val modality: String,
    val modelVersion: String? = null,
    val vector: FloatArray? = null,
    val credentialValue: String? = null,
    val householdId: UUID? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IdentityAssertion) return false
        return modality == other.modality &&
            modelVersion == other.modelVersion &&
            (vector == null && other.vector == null || (vector != null && other.vector != null && vector.contentEquals(other.vector))) &&
            credentialValue == other.credentialValue &&
            householdId == other.householdId
    }

    override fun hashCode(): Int {
        var result = modality.hashCode()
        result = 31 * result + (modelVersion?.hashCode() ?: 0)
        result = 31 * result + (vector?.contentHashCode() ?: 0)
        result = 31 * result + (credentialValue?.hashCode() ?: 0)
        result = 31 * result + (householdId?.hashCode() ?: 0)
        return result
    }
}

sealed interface IdentityResolutionResult {
    data class Matched(
        val profileId: UUID,
        val profileName: String,
        val modality: String,
        val confidence: Float,
        val distance: Float?
    ) : IdentityResolutionResult

    data class Unmatched(
        val reason: WeighInFailureReason,
        val message: String,
        val bestDistance: Float? = null,
        val candidateProfileId: UUID? = null,
        val retryAllowed: Boolean = true
    ) : IdentityResolutionResult
}

interface IdentityResolverPort {
    val modality: String
    fun resolve(assertion: IdentityAssertion): IdentityResolutionResult
}
