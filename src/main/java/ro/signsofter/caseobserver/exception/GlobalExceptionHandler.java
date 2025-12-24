package ro.signsofter.caseobserver.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;

import java.util.Map;

@ControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidationExceptions(MethodArgumentNotValidException ex) {
        // Prioritize @Size errors over @Pattern errors for better UX (length check before pattern check)
        String errorMessage = ex.getBindingResult().getAllErrors().stream()
                .filter(error -> error.getDefaultMessage() != null && 
                        error.getDefaultMessage().contains("must be at least"))
                .findFirst()
                .map(error -> error.getDefaultMessage())
                .orElseGet(() -> {
                    // If no @Size error found, return the first error
                    return ex.getBindingResult().getAllErrors().isEmpty() 
                            ? "Validation failed" 
                            : ex.getBindingResult().getAllErrors().get(0).getDefaultMessage();
                });
        
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", errorMessage != null ? errorMessage : "Validation failed"));
    }
    
    @ExceptionHandler(PortalQueryException.class)
    public ResponseEntity<Map<String, String>> handlePortalQueryException(PortalQueryException ex) {
        String errorMessage = ex.getMessage();
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", errorMessage != null ? errorMessage : "Portal query failed"));
    }
    
    @ExceptionHandler(IncorrectPasswordException.class)
    public ResponseEntity<Map<String, String>> handleIncorrectPasswordException(IncorrectPasswordException ex) {
        String errorMessage = ex.getMessage();
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", errorMessage != null ? errorMessage : "Current password is incorrect"));
    }
    
    @ExceptionHandler(CaseAlreadyExistsException.class)
    public ResponseEntity<Map<String, String>> handleCaseAlreadyExistsException(CaseAlreadyExistsException ex) {
        String errorMessage = ex.getMessage();
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", errorMessage != null ? errorMessage : "Case already exists"));
    }
    
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgumentException(IllegalArgumentException ex) {
        String errorMessage = ex.getMessage();
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", errorMessage != null ? errorMessage : "Invalid request"));
    }
}