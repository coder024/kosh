package io.kosh.reconciliation;

import io.kosh.auth.CurrentUser;
import io.kosh.bank.SimulatedBank;
import io.kosh.common.ApiException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@RestController
public class ReconciliationController {

    private final ReconciliationService service;
    private final CurrentUser currentUser;

    public ReconciliationController(ReconciliationService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    /** The (simulated) bank statement. Defaults to the last 7 days. */
    @GetMapping("/v1/bank/statement")
    public List<SimulatedBank.Line> statement(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(defaultValue = "false") boolean simulateErrors) {
        Range r = range(from, to);
        return service.bankFeed(currentUser.merchantId(), r.from(), r.to(), simulateErrors);
    }

    @GetMapping(value = "/v1/bank/statement.csv", produces = "text/csv")
    public ResponseEntity<String> statementCsv(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                               @RequestParam(defaultValue = "false") boolean simulateErrors) {
        Range r = range(from, to);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"statement-" + r.from() + "-" + r.to() + ".csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(ReconciliationService.toCsv(service.bankFeed(currentUser.merchantId(), r.from(), r.to(), simulateErrors)));
    }

    public record FeedRequest(LocalDate from, LocalDate to, Boolean simulateErrors) {}

    /** Reconcile against the bank feed. simulateErrors=true tampers with the feed to show what discrepancies look like. */
    @PostMapping("/v1/reconciliations")
    @ResponseStatus(HttpStatus.CREATED)
    public ReconciliationService.Run run(@RequestBody(required = false) FeedRequest req) {
        FeedRequest q = req == null ? new FeedRequest(null, null, false) : req;
        Range r = range(q.from(), q.to());
        return service.reconcileWithBankFeed(currentUser.merchantId(), r.from(), r.to(), Boolean.TRUE.equals(q.simulateErrors()), "BANK_FEED");
    }

    /** Reconcile against a statement you upload as CSV (Content-Type: text/csv). */
    @PostMapping(value = "/v1/reconciliations/upload", consumes = {"text/csv", "text/plain"})
    @ResponseStatus(HttpStatus.CREATED)
    public ReconciliationService.Run upload(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                            @RequestBody String csv) {
        Range r = range(from, to);
        return service.reconcileUpload(currentUser.merchantId(), r.from(), r.to(), csv);
    }

    @GetMapping("/v1/reconciliations")
    public List<ReconciliationService.Run> list() {
        return service.list(currentUser.merchantId(), 20);
    }

    @GetMapping("/v1/reconciliations/{id}")
    public ReconciliationService.Run get(@PathVariable UUID id) {
        return service.get(currentUser.merchantId(), id);
    }

    private record Range(LocalDate from, LocalDate to) {}

    private static Range range(LocalDate from, LocalDate to) {
        LocalDate t = to == null ? SimulatedBank.today() : to;
        LocalDate f = from == null ? t.minusDays(6) : from;
        if (f.isAfter(t) || ChronoUnit.DAYS.between(f, t) > 92) {
            throw ApiException.badRequest("INVALID_RANGE", "from must be on or before to, at most 92 days apart");
        }
        return new Range(f, t);
    }
}
