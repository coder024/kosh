package io.kosh.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    Optional<Payment> findByIdAndMerchantId(UUID id, UUID merchantId);
    Page<Payment> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);
    Page<Payment> findByMerchantIdAndSellerIdOrderByCreatedAtDesc(UUID merchantId, UUID sellerId, Pageable pageable);

    /** Row lock: two refunds on one payment run one after the other, never both on stale numbers. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id and p.merchantId = :merchantId")
    Optional<Payment> lockForMerchant(@Param("id") UUID id, @Param("merchantId") UUID merchantId);
}
