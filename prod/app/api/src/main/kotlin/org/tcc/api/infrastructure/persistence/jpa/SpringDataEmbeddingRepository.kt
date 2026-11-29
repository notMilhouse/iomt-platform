package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.EmbeddingJPAEntity
import java.util.UUID

interface EmbeddingMatchProjection {
    fun getProfileId(): UUID
    fun getDistance(): Double
}

@Repository
interface SpringDataEmbeddingRepository : JpaRepository<EmbeddingJPAEntity, UUID> {
    fun findByProfileId(profileId: UUID): List<EmbeddingJPAEntity>

    @Query(
        value = """
            SELECT profile_id AS profileId,
                   (embedding <=> CAST(:queryVector AS vector)) AS distance
            FROM profile_embedding
            WHERE (embedding <=> CAST(:queryVector AS vector)) <= :maxDistance
            ORDER BY distance ASC
            LIMIT 1
        """,
        nativeQuery = true
    )
    fun findBestMatchWithinDistance(
        @Param("queryVector") queryVector: String,
        @Param("maxDistance") maxDistance: Double
    ): EmbeddingMatchProjection?

    @Query(
        value = """
            SELECT profile_id AS profileId,
                   (embedding <=> CAST(:queryVector AS vector)) AS distance
            FROM profile_embedding
            ORDER BY distance ASC
            LIMIT 1
        """,
        nativeQuery = true
    )
    fun findNearest(
        @Param("queryVector") queryVector: String
    ): EmbeddingMatchProjection?
}
