package app.trzosik.spending;

import app.trzosik.household.CurrentHousehold;
import app.trzosik.transaction.Transfers;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SpendingController {

    record InternalRequest(Boolean internal) {}

    static final class BadRequest extends RuntimeException {}

    private final SpendingSummary summary;
    private final MonthTransactions transactions;
    private final Transfers transfers;
    private final CurrentHousehold household;

    SpendingController(SpendingSummary summary, MonthTransactions transactions, Transfers transfers,
                       CurrentHousehold household) {
        this.summary = summary;
        this.transactions = transactions;
        this.transfers = transfers;
        this.household = household;
    }

    /** {@code month} as 2026-11 (default: this month, or the latest with data); {@code owner}: a member's id. */
    @GetMapping("/api/spending/summary")
    SpendingSummary.Summary summary(@RequestParam(required = false) String month,
                                    @RequestParam(required = false) Long owner) {
        return summary.summary(household.id(), month == null ? null : month(month), owner);
    }

    @GetMapping("/api/spending/transactions")
    List<MonthTransactions.Row> transactions(@RequestParam String month,
                                             @RequestParam(required = false) Long category,
                                             @RequestParam(required = false) Long owner,
                                             @RequestParam(defaultValue = "false") boolean internal) {
        return transactions.list(household.id(), month(month), category, owner, internal);
    }

    /** "To przelew między naszymi kontami" (or not): it then counts as neither income nor spending. */
    @PutMapping("/api/transactions/{id}/internal")
    void setInternal(@PathVariable long id, @RequestBody InternalRequest body) {
        if (body == null || body.internal() == null) {
            throw new BadRequest();
        }
        transfers.setInternal(household.id(), id, body.internal());
    }

    private static YearMonth month(String value) {
        try {
            return YearMonth.parse(value);
        } catch (DateTimeParseException e) {
            throw new BadRequest();
        }
    }

    @ExceptionHandler(BadRequest.class)
    ResponseEntity<Map<String, String>> badRequest() {
        return ResponseEntity.badRequest().body(Map.of("error", "BAD_REQUEST"));
    }

    @ExceptionHandler(Transfers.NotFound.class)
    ResponseEntity<Map<String, String>> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "NOT_FOUND"));
    }
}
