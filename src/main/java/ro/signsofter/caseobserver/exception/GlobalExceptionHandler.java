package ro.signsofter.caseobserver.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import lombok.extern.slf4j.Slf4j;



@Slf4j
@ControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationExceptions(MethodArgumentNotValidException ex) {

        // Log full validation details for debugging
        log.warn("Validation error: {}", ex.getBindingResult().getAllErrors());

        // Prioritize @Size errors over @Pattern errors for better UX
        String errorMessage = ex.getBindingResult().getAllErrors().stream()
                .filter(error -> error.getDefaultMessage() != null &&
                        error.getDefaultMessage().contains("must be at least"))
                .findFirst()
                .map(error -> error.getDefaultMessage())
                .orElseGet(() ->
                        ex.getBindingResult().getAllErrors().isEmpty()
                        ? "Invalid input provided"
                        : ex.getBindingResult().getAllErrors().get(0).getDefaultMessage()
                );
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse("Validation failed", errorMessage));
        }

    @ExceptionHandler(PortalQueryException.class)
    public ResponseEntity<ErrorResponse> handlePortalQueryException(PortalQueryException ex) {

        log.error("Portal query error", ex);

        String userMessage = "Unable to fetch case data from court portal. Please try again later.";
                if (ex.getMessage() != null && ex.getMessage().toLowerCase().contains("not found")) {
                userMessage = "Case not found in court portal. Please verify the case details.";
                }
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse("Case fetch failed", userMessage));
        }
    
    @ExceptionHandler(IncorrectPasswordException.class)
    public ResponseEntity<ErrorResponse> handleIncorrectPasswordException(IncorrectPasswordException ex) {

        log.warn("Incorrect password attempt: {}", ex.getMessage());

        String userMessage = ex.getMessage() != null
                ? ex.getMessage()
                : "Current password is incorrect";
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse("Authentication failed", userMessage));
        }

    @ExceptionHandler(CaseAlreadyExistsException.class)
    public ResponseEntity<ErrorResponse> handleCaseAlreadyExistsException(CaseAlreadyExistsException ex) {

        log.warn("Case already exists: {}", ex.getMessage());

        String userMessage = ex.getMessage() != null
                ? ex.getMessage()
                : "Case already exists";
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse("Conflict", userMessage));
        }
        
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgumentException(IllegalArgumentException ex) {

        log.warn("Invalid argument: {}", ex.getMessage());

        String userMessage = ex.getMessage() != null
                ? ex.getMessage()
                : "Invalid request";
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse("Invalid request", userMessage));
        }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGenericException(Exception ex) {

        log.error("Unhandled exception occurred", ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse(
                    "Internal server error",
                    "An unexpected error occurred. Please try again later."
                ));
        }


}
