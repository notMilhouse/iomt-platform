package org.tcc.api.infrastructure.persistence.adapter

import jakarta.persistence.criteria.Predicate
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Component
import org.tcc.api.domain.governance.AuditEntry
import org.tcc.api.domain.governance.AuditEntryRepository
import org.tcc.api.infrastructure.persistence.entity.AuditEntryJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataAuditEntryRepository
import java.time.Instant
import java.util.UUID

@Component
class JPAAuditEntryRepository(
    private val springDataRepository: SpringDataAuditEntryRepository
) : AuditEntryRepository {
    override fun save(entry: AuditEntry): AuditEntry =
        springDataRepository.save(AuditEntryJPAEntity.fromDomain(entry)).toDomain()

    override fun findByHouseholdId(
        householdId: UUID,
        action: String?,
        resourceType: String?,
        from: Instant?,
        to: Instant?,
        limit: Int
    ): List<AuditEntry> {
        val spec = Specification<AuditEntryJPAEntity> { root, _, cb ->
            val predicates = mutableListOf<Predicate>()
            predicates += cb.equal(root.get<UUID>("householdId"), householdId)
            if (!action.isNullOrBlank()) {
                predicates += cb.equal(root.get<String>("action"), action.trim().uppercase())
            }
            if (!resourceType.isNullOrBlank()) {
                predicates += cb.equal(root.get<String>("resourceType"), resourceType.trim().uppercase())
            }
            if (from != null) {
                predicates += cb.greaterThanOrEqualTo(root.get("createdAt"), from)
            }
            if (to != null) {
                predicates += cb.lessThanOrEqualTo(root.get("createdAt"), to)
            }
            cb.and(*predicates.toTypedArray())
        }
        val pageable = PageRequest.of(0, limit.coerceIn(1, 1000), Sort.by(Sort.Direction.DESC, "createdAt"))
        return springDataRepository.findAll(spec, pageable).content.map { it.toDomain() }
    }
}
