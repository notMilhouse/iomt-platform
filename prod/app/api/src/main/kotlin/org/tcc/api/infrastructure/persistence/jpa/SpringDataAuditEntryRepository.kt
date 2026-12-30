package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.AuditEntryJPAEntity
import java.util.UUID

@Repository
interface SpringDataAuditEntryRepository :
    JpaRepository<AuditEntryJPAEntity, UUID>,
    JpaSpecificationExecutor<AuditEntryJPAEntity>
