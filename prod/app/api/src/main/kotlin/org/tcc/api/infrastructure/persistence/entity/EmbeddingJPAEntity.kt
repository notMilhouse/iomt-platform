package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Array
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import org.tcc.api.domain.embedding.Embedding
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "profile_embedding")
class EmbeddingJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "profile_id", nullable = false)
    val profileId: UUID,

    @JdbcTypeCode(SqlTypes.VECTOR)
    @Array(length = Embedding.DEFAULT_DIMENSION)
    @Column(name = "embedding", columnDefinition = "vector(512)", nullable = false)
    val embedding: FloatArray,

    @Column(name = "model_version", nullable = false, length = 64)
    val modelVersion: String,

    @Column(name = "detection_confidence")
    val detectionConfidence: Float?,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): Embedding = Embedding(
        id = id,
        profileId = profileId,
        featureVector = embedding.copyOf(),
        modelVersion = modelVersion,
        detectionConfidence = detectionConfidence,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(embedding: Embedding): EmbeddingJPAEntity = EmbeddingJPAEntity(
            id = embedding.id,
            profileId = embedding.profileId,
            embedding = embedding.featureVector.copyOf(),
            modelVersion = embedding.modelVersion,
            detectionConfidence = embedding.detectionConfidence,
            createdAt = embedding.createdAt
        )
    }
}
