package io.kosh.payout;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PayoutRepository extends JpaRepository<Payout, UUID> {
    Optional<Payout> findByIdAndMerchantId(UUID id, UUID merchantId);
    Page<Payout> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);
    Page<Payout> findByMerchantIdAndSellerIdOrderByCreatedAtDesc(UUID merchantId, UUID sellerId, Pageable pageable);
    Page<Payout> findByMerchantIdAndStatusOrderByCreatedAtDesc(UUID merchantId, PayoutStatus status, Pageable pageable);
}
