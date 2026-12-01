package app.trzosik.importing;

import java.util.List;
import org.springframework.http.HttpStatus;

/** An import error with a stable code the frontend maps to Polish text. Carries line numbers, never content. */
class ImportException extends RuntimeException {

    enum Code {
        EMPTY_FILE(HttpStatus.BAD_REQUEST),
        FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE),
        UNKNOWN_FORMAT(HttpStatus.UNPROCESSABLE_ENTITY),
        UNREADABLE_ROWS(HttpStatus.UNPROCESSABLE_ENTITY),
        TOO_MANY_ROWS(HttpStatus.UNPROCESSABLE_ENTITY),
        ALREADY_IMPORTED(HttpStatus.CONFLICT),
        PREVIEW_EXPIRED(HttpStatus.GONE);

        final HttpStatus status;

        Code(HttpStatus status) {
            this.status = status;
        }
    }

    private final Code code;
    private final List<Integer> lines;

    ImportException(Code code) {
        this(code, List.of());
    }

    ImportException(Code code, List<Integer> lines) {
        super(code.name(), null, false, false);
        this.code = code;
        this.lines = List.copyOf(lines);
    }

    Code code() {
        return code;
    }

    List<Integer> lines() {
        return lines;
    }
}
