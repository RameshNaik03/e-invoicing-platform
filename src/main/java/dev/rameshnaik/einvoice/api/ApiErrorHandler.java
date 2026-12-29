package dev.rameshnaik.einvoice.api;

import dev.rameshnaik.einvoice.ai.AiUnavailableException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.parser.InvalidInvoiceFileException;
import dev.rameshnaik.einvoice.parser.PdfWithoutInvoiceDataException;
import dev.rameshnaik.einvoice.service.DemoLimitException;
import dev.rameshnaik.einvoice.service.FileAlreadyUploadedException;
import dev.rameshnaik.einvoice.service.UploadBusyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/** Turns expected exceptions into clear HTTP answers. */
@RestControllerAdvice
public class ApiErrorHandler {

    public record ApiError(String message) {
    }

    /** An error the screens act on, so they get a fixed code instead of having to read the message. */
    public record CodedApiError(String message, String code) {
    }

    @ExceptionHandler(InvalidInvoiceFileException.class)
    public ResponseEntity<ApiError> invalidFile(InvalidInvoiceFileException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError(e.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> tooLarge(MaxUploadSizeExceededException e) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(new ApiError("The file is larger than 5 MB."));
    }

    /** An upload without a file, or one that broke off. */
    @ExceptionHandler({MultipartException.class, MissingServletRequestPartException.class})
    public ResponseEntity<ApiError> noFile(Exception e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ApiError("The request contains no complete file."));
    }

    /** 503: nothing is wrong with the file, so the user may simply try again. */
    @ExceptionHandler(UploadBusyException.class)
    public ResponseEntity<ApiError> uploadBusy(UploadBusyException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "5")
                .body(new ApiError(e.getMessage()));
    }

    /** A plain PDF. The upload screen then offers to read it with AI. */
    @ExceptionHandler(PdfWithoutInvoiceDataException.class)
    public ResponseEntity<CodedApiError> plainPdf(PdfWithoutInvoiceDataException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new CodedApiError(e.getMessage(), "PDF_WITHOUT_INVOICE_DATA"));
    }

    /** 503: the request was fine, but the AI could not help right now. */
    @ExceptionHandler(AiUnavailableException.class)
    public ResponseEntity<ApiError> aiUnavailable(AiUnavailableException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiError(e.getMessage()));
    }

    @ExceptionHandler(DemoLimitException.class)
    public ResponseEntity<ApiError> demoLimit(DemoLimitException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(e.retryAfter().toSeconds() + 1))
                .body(new ApiError(e.getMessage()));
    }

    @ExceptionHandler(ActionRefusedException.class)
    public ResponseEntity<ApiError> refused(ActionRefusedException e) {
        HttpStatus status = switch (e.reason()) {
            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(new ApiError(e.getMessage()));
    }

    @ExceptionHandler(FileAlreadyUploadedException.class)
    public ResponseEntity<ApiError> alreadyUploaded(FileAlreadyUploadedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiError(e.getMessage()));
    }
}
