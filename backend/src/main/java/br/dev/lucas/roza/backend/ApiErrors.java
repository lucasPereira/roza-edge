package br.dev.lucas.roza.backend;

import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
final class ApiErrors {
    record ApiError(String message) {}

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> requestError(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).body(new ApiError(exception.getReason()));
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<ApiError> uploadError(MultipartException exception) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
                .body(new ApiError("Could not read the upload. Check its size and file count."));
    }

    @ExceptionHandler(IOException.class)
    ResponseEntity<ApiError> storageFailure() {
        return ResponseEntity.internalServerError().body(new ApiError("Could not access the refactoring workspace."));
    }

    @ExceptionHandler({
        org.springframework.web.bind.MethodArgumentNotValidException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
        org.springframework.web.bind.MissingServletRequestParameterException.class
    })
    ResponseEntity<ApiError> badInput() {
        return ResponseEntity.badRequest().body(new ApiError("Check the request fields and try again."));
    }
}
