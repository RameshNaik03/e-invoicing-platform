package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.parser.InvalidInvoiceFileException;
import dev.rameshnaik.einvoice.service.FileAlreadyUploadedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns expected exceptions into clear HTTP answers. */
@RestControllerAdvice
public class ApiErrorHandler {

    public record ApiError(String message) {
    }

    @ExceptionHandler(InvalidInvoiceFileException.class)
    public ResponseEntity<ApiError> invalidFile(InvalidInvoiceFileException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError(e.getMessage()));
    }

    @ExceptionHandler(FileAlreadyUploadedException.class)
    public ResponseEntity<ApiError> alreadyUploaded(FileAlreadyUploadedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(e.getMessage()));
    }
}
