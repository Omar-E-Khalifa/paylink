package com.uni.paylink.wallet.repository;

import com.uni.paylink.wallet.entity.LedgerEntry;
import com.uni.paylink.wallet.entity.LedgerEntryType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Read/write port over the append-only ledger (module-private, ADR-0001).
 *
 * <p>There is no update or delete method on purpose: a mistake is a new compensating entry (L2).
 */
public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    /** The newest entry carries the current available and held balances. */
    Optional<LedgerEntry> findFirstByWalletIdOrderByIdDesc(UUID walletId);

    List<LedgerEntry> findByWalletIdOrderByIdDesc(UUID walletId, Pageable pageable);

    Optional<LedgerEntry> findFirstByWalletIdAndEntryTypeAndReference(
            UUID walletId, LedgerEntryType entryType, String reference);

    Optional<LedgerEntry> findFirstByPaymentIdAndEntryType(UUID paymentId, LedgerEntryType entryType);

    boolean existsByPaymentIdAndEntryType(UUID paymentId, LedgerEntryType entryType);
}
