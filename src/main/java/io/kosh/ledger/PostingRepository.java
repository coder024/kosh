package io.kosh.ledger;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface PostingRepository extends JpaRepository<Posting, Long> {

    Page<Posting> findByAccountIdOrderByIdDesc(UUID accountId, Pageable pageable);

    List<Posting> findByEntryIdOrderById(UUID entryId);

    interface CurrencyTotals {
        String getCurrency();
        long getTotalDebits();
        long getTotalCredits();
    }

    String TOTALS_SELECT = """
            select p.currency as currency,
                   coalesce(sum(case when p.direction = io.kosh.ledger.Direction.DEBIT then p.amount else 0 end), 0) as totalDebits,
                   coalesce(sum(case when p.direction = io.kosh.ledger.Direction.CREDIT then p.amount else 0 end), 0) as totalCredits
              from Posting p
            """;

    @Query(TOTALS_SELECT + " group by p.currency order by p.currency")
    List<CurrencyTotals> totalsByCurrency();

    @Query(TOTALS_SELECT + """
             where p.entryId in (select e.id from JournalEntry e where e.merchantId = :merchantId)
             group by p.currency order by p.currency
            """)
    List<CurrencyTotals> totalsByCurrencyForMerchant(@Param("merchantId") UUID merchantId);
}
