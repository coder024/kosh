package io.kosh.ledger;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, UUID> {

    /**
     * SELECT ... ORDER BY id FOR UPDATE. Every writer locks accounts in the same (id) order,
     * so two payments touching the same accounts can never deadlock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from LedgerAccount a where a.id in :ids order by a.id")
    List<LedgerAccount> lockAllInIdOrder(@Param("ids") Collection<UUID> ids);

    // The two id lookups below return ids only, not entities. Loading an account here and
    // then locking it in LedgerService.post would leave a stale copy in the persistence context.
    @Query("""
            select a.id from LedgerAccount a
             where a.merchantId = :merchantId and a.type = :type
               and a.currency = :currency and a.sellerId is null
            """)
    Optional<UUID> findHouseAccountId(@Param("merchantId") UUID merchantId,
                                             @Param("type") AccountType type,
                                             @Param("currency") String currency);

    @Query("select a.id from LedgerAccount a where a.sellerId = :sellerId and a.type = :type and a.currency = :currency")
    Optional<UUID> findSellerAccountId(@Param("sellerId") UUID sellerId, @Param("type") AccountType type,
                                       @Param("currency") String currency);

    @Query("select a.balance from LedgerAccount a where a.id = :id")
    long balanceOf(@Param("id") UUID id);

    /** Seller accounts of one type with a balance of at least minBalance: the payout candidates. */
    @Query("""
            select a from LedgerAccount a
             where a.merchantId = :merchantId and a.type = :type and a.balance >= :minBalance
             order by a.id
            """)
    List<LedgerAccount> findWithBalanceAtLeast(@Param("merchantId") UUID merchantId, @Param("type") AccountType type,
                                               @Param("minBalance") long minBalance);

    List<LedgerAccount> findBySellerIdAndTypeOrderByCurrency(UUID sellerId, AccountType type);

    Optional<LedgerAccount> findByIdAndMerchantId(UUID id, UUID merchantId);

    List<LedgerAccount> findByMerchantIdOrderByTypeAscCurrencyAsc(UUID merchantId);
}
