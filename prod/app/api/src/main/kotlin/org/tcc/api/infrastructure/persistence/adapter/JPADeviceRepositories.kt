package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.device.Cluster
import org.tcc.api.domain.device.ClusterRepository
import org.tcc.api.domain.device.DeviceModule
import org.tcc.api.domain.device.DeviceModuleRepository
import org.tcc.api.infrastructure.persistence.entity.ClusterJPAEntity
import org.tcc.api.infrastructure.persistence.entity.DeviceModuleJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataClusterRepository
import org.tcc.api.infrastructure.persistence.jpa.SpringDataDeviceModuleRepository
import java.util.UUID

@Component
class JPAClusterRepository(
    private val springDataRepository: SpringDataClusterRepository
) : ClusterRepository {
    override fun save(cluster: Cluster): Cluster =
        springDataRepository.save(ClusterJPAEntity.fromDomain(cluster)).toDomain()

    override fun findById(id: UUID): Cluster? =
        springDataRepository.findById(id).map { it.toDomain() }.orElse(null)

    override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Cluster? =
        springDataRepository.findByIdAndHouseholdId(id, householdId)?.toDomain()

    override fun findBySlug(slug: String): Cluster? =
        springDataRepository.findBySlug(slug)?.toDomain()

    override fun findAllByHouseholdId(householdId: UUID): List<Cluster> =
        springDataRepository.findAllByHouseholdIdOrderByCreatedAtAsc(householdId).map { it.toDomain() }

    override fun findByHouseholdIdAndPathPrefix(householdId: UUID, pathPrefix: String): List<Cluster> =
        springDataRepository.findSubtreeByPath(householdId, pathPrefix.trimEnd('/')).map { it.toDomain() }
}

@Component
class JPADeviceModuleRepository(
    private val springDataRepository: SpringDataDeviceModuleRepository
) : DeviceModuleRepository {
    override fun save(device: DeviceModule): DeviceModule =
        springDataRepository.save(DeviceModuleJPAEntity.fromDomain(device)).toDomain()

    override fun findByDeviceId(deviceId: String): DeviceModule? =
        springDataRepository.findByDeviceId(deviceId)?.toDomain()

    override fun findAllByHouseholdId(householdId: UUID): List<DeviceModule> =
        springDataRepository.findAllByHouseholdId(householdId).map { it.toDomain() }

    override fun countByClusterId(clusterId: UUID): Long =
        springDataRepository.countByClusterId(clusterId)
}
