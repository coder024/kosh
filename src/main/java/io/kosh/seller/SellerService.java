package io.kosh.seller;

import io.kosh.common.ApiException;
import io.kosh.ledger.LedgerService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class SellerService {

    private final SellerRepository sellers;
    private final LedgerService ledger;

    public SellerService(SellerRepository sellers, LedgerService ledger) {
        this.sellers = sellers;
        this.ledger = ledger;
    }

    /** Creating a seller also opens their payable accounts, so payments never race to create them. */
    @Transactional
    public Seller create(UUID merchantId, String name, String email, String externalRef) {
        if (externalRef != null && sellers.existsByMerchantIdAndExternalRef(merchantId, externalRef)) {
            throw ApiException.conflict("DUPLICATE_EXTERNAL_REF", "A seller with this externalRef already exists");
        }
        Seller seller = sellers.save(new Seller(merchantId, name.trim(), email, externalRef));
        ledger.openSellerAccounts(merchantId, seller.getId());
        return seller;
    }

    public Seller get(UUID merchantId, UUID sellerId) {
        return sellers.findByIdAndMerchantId(sellerId, merchantId)
                .orElseThrow(() -> ApiException.notFound("Seller"));
    }
}
