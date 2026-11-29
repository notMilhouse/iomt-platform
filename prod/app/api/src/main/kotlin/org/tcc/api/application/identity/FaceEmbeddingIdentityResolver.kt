package org.tcc.api.application.identity

import org.springframework.stereotype.Component
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.event.WeighInFailureReason
import org.tcc.api.domain.identity.IdentityAssertion
import org.tcc.api.domain.identity.IdentityResolutionResult
import org.tcc.api.domain.identity.IdentityResolverPort
import org.tcc.api.infrastructure.config.BiometricsProperties
import org.tcc.api.infrastructure.metrics.HubMetrics

@Component
class FaceEmbeddingIdentityResolver(
    private val embeddingRepository: EmbeddingRepository,
    private val biometricsProperties: BiometricsProperties,
    private val hubMetrics: HubMetrics
) : IdentityResolverPort {

    override val modality: String = MODALITY

    override fun resolve(assertion: IdentityAssertion): IdentityResolutionResult {
        val vector = assertion.vector
            ?: return IdentityResolutionResult.Unmatched(
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = "Identity assertion for '$MODALITY' requires a non-null embedding vector.",
                retryAllowed = false
            )

        val validationError = runCatching {
            Embedding.validateVector(vector, biometricsProperties.embeddingDimension)
            null
        }.getOrElse { it.message ?: "Invalid embedding vector." }

        if (validationError != null) {
            return IdentityResolutionResult.Unmatched(
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = validationError,
                retryAllowed = false
            )
        }

        val modelVersion = assertion.modelVersion?.trim()
        if (modelVersion.isNullOrBlank()) {
            return IdentityResolutionResult.Unmatched(
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = "Model version must not be blank.",
                retryAllowed = false
            )
        }

        if (modelVersion != biometricsProperties.activeModelVersion) {
            return IdentityResolutionResult.Unmatched(
                reason = WeighInFailureReason.MODEL_VERSION_MISMATCH,
                message = "Expected model version '${biometricsProperties.activeModelVersion}', but received '$modelVersion'.",
                retryAllowed = false
            )
        }

        val maxDistance = biometricsProperties.maxCosineDistance
        val match = hubMetrics.timeVectorSearch {
            embeddingRepository.findClosestMatch(
                queryVector = vector,
                modelVersion = modelVersion,
                maxDistance = maxDistance,
                householdId = assertion.householdId
            )
        }

        if (match != null) {
            val confidence = (1.0f - match.cosineDistance).coerceIn(0.0f, 1.0f)
            return IdentityResolutionResult.Matched(
                profileId = match.profileId,
                profileName = match.profileName,
                modality = MODALITY,
                confidence = confidence,
                distance = match.cosineDistance
            )
        }

        val candidate = embeddingRepository.findBestCandidate(
            queryVector = vector,
            modelVersion = modelVersion,
            householdId = assertion.householdId
        )

        return IdentityResolutionResult.Unmatched(
            reason = WeighInFailureReason.NO_PROFILE_MATCH,
            message = "No enrolled profile matched within cosine distance threshold $maxDistance",
            bestDistance = candidate?.cosineDistance,
            candidateProfileId = candidate?.profileId,
            retryAllowed = true
        )
    }

    companion object {
        const val MODALITY = "face_embedding"
    }
}
