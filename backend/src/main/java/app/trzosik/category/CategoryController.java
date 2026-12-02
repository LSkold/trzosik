package app.trzosik.category;

import app.trzosik.household.CurrentHousehold;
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
class CategoryController {

    record ChooseRequest(Long categoryId) {}

    record ChooseResult(int updated) {}

    private final Merchants merchants;
    private final CurrentHousehold household;

    CategoryController(Merchants merchants, CurrentHousehold household) {
        this.merchants = merchants;
        this.household = household;
    }

    @GetMapping("/api/categories")
    List<Merchants.Category> categories() {
        return merchants.categories();
    }

    private static final int MAX_EXCLUDE = 2000;

    /** Merchants whose transactions have no category yet ("Przypisz"); {@code exclude}: skipped in this visit. */
    @GetMapping("/api/merchants/uncategorized")
    Merchants.UncategorizedList uncategorized(@RequestParam(required = false) List<Long> exclude) {
        List<Long> skipped = exclude == null ? List.of() : exclude.stream().limit(MAX_EXCLUDE).toList();
        return merchants.uncategorized(household.id(), skipped);
    }

    @PutMapping("/api/merchants/{id}/category")
    ChooseResult choose(@PathVariable long id, @RequestBody ChooseRequest body) {
        if (body == null || body.categoryId() == null) {
            throw new Merchants.InvalidCategory();
        }
        return new ChooseResult(merchants.choose(household.id(), id, body.categoryId()));
    }

    @ExceptionHandler(Merchants.NotFound.class)
    ResponseEntity<Map<String, String>> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "NOT_FOUND"));
    }

    @ExceptionHandler(Merchants.InvalidCategory.class)
    ResponseEntity<Map<String, String>> invalid() {
        return ResponseEntity.badRequest().body(Map.of("error", "INVALID_CATEGORY"));
    }
}
