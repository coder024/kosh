package io.kosh.seller;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SellerRepository extends JpaRepository<Seller, UUID> {
    Optional<Seller> findByIdAndMerchantId(UUID id, UUID merchantId);
    Page<Seller> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId, Pageable pageable);
    boolean existsByMerchantIdAndExternalRef(UUID merchantId, String externalRef);
}
