package io.kosh.ops;

import io.kosh.ledger.LedgerService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Kosh staff only (OPS or ADMIN role). */
@RestController
@RequestMapping("/v1/ops")
public class OpsController {

    private final LedgerService ledger;

    public OpsController(LedgerService ledger) {
        this.ledger = ledger;
    }

    /** Debits and credits across every merchant. Any line with balanced=false is an incident. */
    @GetMapping("/trial-balance")
    public List<LedgerService.TrialBalanceLine> trialBalance() {
        return ledger.trialBalance(null);
    }
}
