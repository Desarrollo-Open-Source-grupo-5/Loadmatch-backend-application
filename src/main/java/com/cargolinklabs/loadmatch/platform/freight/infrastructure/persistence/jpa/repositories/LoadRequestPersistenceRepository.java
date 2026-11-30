package com.cargolinklabs.loadmatch.platform.freight.infrastructure.persistence.jpa.repositories;

import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.LoadRequestStatus;
import com.cargolinklabs.loadmatch.platform.freight.infrastructure.persistence.jpa.entities.LoadRequestPersistenceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for load request persistence entities
 */
@Repository
public interface LoadRequestPersistenceRepository extends JpaRepository<LoadRequestPersistenceEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select load from LoadRequestPersistenceEntity load where load.id = :id")
    Optional<LoadRequestPersistenceEntity> findByIdForUpdate(@Param("id") UUID id);

    List<LoadRequestPersistenceEntity> findByShipperIdOrderByCreatedAtDesc(UUID shipperId);

    List<LoadRequestPersistenceEntity> findByStatusOrderByPublishedAtDesc(LoadRequestStatus status);
}
