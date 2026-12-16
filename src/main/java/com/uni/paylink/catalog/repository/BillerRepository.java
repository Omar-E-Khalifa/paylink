package com.uni.paylink.catalog.repository;

import com.uni.paylink.catalog.entity.Biller;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence port of {@code billers}, module-private (ADR-0001). */
public interface BillerRepository extends JpaRepository<Biller, UUID> {

    Optional<Biller> findByCode(String code);

    boolean existsByCode(String code);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    List<Biller> findAllByOrderByCodeAsc();

    List<Biller> findAllByActiveTrueOrderByNameAsc();
}
