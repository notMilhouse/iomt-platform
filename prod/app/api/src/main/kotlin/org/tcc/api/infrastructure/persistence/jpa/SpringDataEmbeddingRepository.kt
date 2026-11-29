package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.EmbeddingJPAEntity
import java.util.UUID

interface EmbeddingMatchProjection {
    fun getProfileId(): UUID
    fun getProfileName(): String
    fun getCosineDistance(): Double
}

@Repository
interface SpringDataEmbeddingRepository : JpaRepository<EmbeddingJPAEntity, UUID> {

    fun findByProfileIdOrderByCreatedAtDesc(profileId: UUID): List<EmbeddingJPAEntity>

    @Query(
        value = """
            SELECT
                pe.profile_id AS profileId,
                p.name AS profileName,
                CAST(pe.embedding <=> CAST(:queryVector AS vector) AS double precision) AS cosineDistance
            FROM profile_embedding pe
            JOIN profile p ON p.id = pe.profile_id
            WHERE pe.model_version = :modelVersion
              AND (pe.embedding <=> CAST(:queryVector AS vector)) <= :maxDistance
            ORDER BY cosineDistance ASC
            LIMIT 1
        """,
        nativeQuery = true
    )
    fun findClosestMatch(
        @Param("queryVector") queryVector: String,
        @Param("modelVersion") modelVersion: String,
        @Param("maxDistance") maxDistance: Double
    ): EmbeddingMatchProjection?

    @Query(
        value = """
            SELECT
                pe.profile_id AS profileId,
                p.name AS profileName,
                CAST(pe.embedding <=> CAST(:queryVector AS vector) AS double precision) AS cosineDistance
            FROM profile_embedding pe
            JOIN profile p ON p.id = pe.profile_id
            WHERE pe.model_version = :modelVersion
              AND p.household_id = :householdId
              AND (pe.embedding <=> CAST(:queryVector AS vector)) <= :maxDistance
            ORDER BY cosineDistance ASC
            LIMIT 1
        """,
        nativeQuery = true
    )
    fun findClosestMatchInHousehold(
        @Param("queryVector") queryVector: String,
        @Param("modelVersion") modelVersion: String,
        @Param("maxDistance") maxDistance: Double,
        @Param("householdId") householdId: UUID
    ): EmbeddingMatchProjection?

    @Query(
        value = """
            SELECT
                pe.profile_id AS profileId,
                p.name AS profileName,
                CAST(pe.embedding <=> CAST(:queryVector AS vector) AS double precision) AS cosineDistance
            FROM profile_embedding pe
            JOIN profile p ON p.id = pe.profile_id
            WHERE pe.model_version = :modelVersion
            ORDER BY cosineDistance ASC
            LIMIT 1
        """,
        nativeQuery = true
    )
    fun findBestCandidate(
        @Param("queryVector") queryVector: String,
        @Param("modelVersion") modelVersion: String
    ): EmbeddingMatchProjection?

    @Query(
        value = """
            SELECT
                pe.profile_id AS profileId,
                p.name AS profileName,
                CAST(pe.embedding <=> CAST(:queryVector AS vector) AS double precision) AS cosineDistance
            FROM profile_embedding pe
            JOIN profile p ON p.id = pe.profile_id
            WHERE pe.model_version = :modelVersion
              AND p.household_id = :householdId
            ORDER BY cosineDistance ASC
            LIMIT 1
        """,
        nativeQuery = true
    )
    fun findBestCandidateInHousehold(
        @Param("queryVector") queryVector: String,
        @Param("modelVersion") modelVersion: String,
        @Param("householdId") householdId: UUID
    ): EmbeddingMatchProjection?
}
