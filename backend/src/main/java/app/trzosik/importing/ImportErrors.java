package app.trzosik.importing;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/** {@code {"error": "CODE", "lines": [..]}} for import errors. Never echoes file content. */
@RestControllerAdvice
class ImportErrors {

    @ExceptionHandler(ImportException.class)
    ResponseEntity<Map<String, Object>> imports(ImportException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", e.code().name());
        if (!e.lines().isEmpty()) {
            body.put("lines", e.lines());
        }
        return ResponseEntity.status(e.code().status).body(body);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, Object>> tooLarge() {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("error", "FILE_TOO_LARGE"));
    }

    /** The request came without the file (or with a broken form), e.g. a phone that could not read it. */
    @ExceptionHandler({MissingServletRequestPartException.class, MultipartException.class})
    ResponseEntity<Map<String, Object>> noFile() {
        return ResponseEntity.badRequest().body(Map.of("error", "NO_FILE"));
    }
}
