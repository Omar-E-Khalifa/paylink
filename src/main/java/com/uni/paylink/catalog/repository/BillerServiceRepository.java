package com.uni.paylink.catalog.repository;

import com.uni.paylink.catalog.entity.BillerService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of {@code biller_services}, module-private (ADR-0001). */
public interface BillerServiceRepository extends JpaRepository<BillerService, UUID> {

    List<BillerService> findByBillerIdOrderByCodeAsc(UUID billerId);

    List<BillerService> findByBillerIdAndActiveTrueOrderByCodeAsc(UUID billerId);

    Optional<BillerService> findByIdAndBillerId(UUID id, UUID billerId);

    boolean existsByBillerIdAndCode(UUID billerId, String code);
}
