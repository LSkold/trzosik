package app.trzosik.importing;

import app.trzosik.auth.CurrentUser;
import app.trzosik.household.Accounts;
import app.trzosik.household.CurrentHousehold;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
class ImportController {

    record ConfirmRequest(Map<String, String> labels) {}

    private final ImportService imports;
    private final Accounts accounts;
    private final CurrentHousehold household;
    private final CurrentUser user;

    ImportController(ImportService imports, Accounts accounts, CurrentHousehold household, CurrentUser user) {
        this.imports = imports;
        this.accounts = accounts;
        this.household = household;
        this.user = user;
    }

    /** Reads the file in memory and returns a preview. Nothing is stored yet. */
    @PostMapping("/api/imports")
    ImportService.Preview preview(@RequestParam("file") MultipartFile file) throws IOException {
        return imports.preview(household.id(), user.id(), file.getBytes());
    }

    @PostMapping("/api/imports/{token}/confirm")
    ImportService.Result confirm(@PathVariable String token, @RequestBody(required = false) ConfirmRequest body) {
        Map<String, String> labels = body == null || body.labels() == null ? Map.of() : body.labels();
        return imports.confirm(household.id(), user.id(), token, labels);
    }

    @GetMapping("/api/imports")
    List<ImportService.Batch> batches() {
        return imports.batches(household.id());
    }

    @GetMapping("/api/accounts")
    List<Accounts.Account> accounts() {
        return accounts.list(household.id());
    }
}
