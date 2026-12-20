package io.kosh.advance;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AdvanceRepository extends JpaRepository<Advance, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Advance a where a.id = :id and a.merchantId = :merchantId")
    Optional<Advance> lockForMerchant(@Param("id") UUID id, @Param("merchantId") UUID merchantId);

    /** The seller's advance currently being repaid, locked so two payouts can't both apply a repayment. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Advance a where a.sellerId = :sellerId and a.currency = :currency and a.status = io.kosh.advance.AdvanceStatus.DISBURSED")
    Optional<Advance> lockActive(@Param("sellerId") UUID sellerId, @Param("currency") String currency);

    Optional<Advance> findByIdAndMerchantId(UUID id, UUID merchantId);

    Page<Advance> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);

    Page<Advance> findByMerchantIdAndSellerIdOrderByCreatedAtDesc(UUID merchantId, UUID sellerId, Pageable pageable);

    @Query("""
            select count(a) > 0 from Advance a where a.sellerId = :sellerId
               and a.status in (io.kosh.advance.AdvanceStatus.APPLIED, io.kosh.advance.AdvanceStatus.APPROVED, io.kosh.advance.AdvanceStatus.DISBURSED)
            """)
    boolean hasOpenAdvance(@Param("sellerId") UUID sellerId);
}
