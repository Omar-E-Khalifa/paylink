package com.uni.paylink.catalog.repository;

import com.uni.paylink.catalog.entity.ServiceField;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of {@code biller_fields}, module-private (ADR-0001). */
public interface ServiceFieldRepository extends JpaRepository<ServiceField, UUID> {

    List<ServiceField> findByServiceIdOrderByPositionAscNameAsc(UUID serviceId);
}
