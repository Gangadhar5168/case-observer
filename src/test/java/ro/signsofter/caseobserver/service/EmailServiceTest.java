package ro.signsofter.caseobserver.service;

import ch.qos.logback.classic.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import ro.signsofter.caseobserver.testutil.LogVerificationHelper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for EmailService.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Email Service Tests")
class EmailServiceTest {

    @Mock
    private JavaMailSender mailSender;

    @InjectMocks
    private EmailService emailService;

    private LogVerificationHelper logVerification;

    @BeforeEach
    void setUp() {
        logVerification = new LogVerificationHelper(EmailService.class);
        // Set default values for @Value fields
        ReflectionTestUtils.setField(emailService, "fromEmail", "noreply@caseobserver.com");
        ReflectionTestUtils.setField(emailService, "emailEnabled", true);
    }

    @AfterEach
    void tearDown() {
        logVerification.cleanup();
    }

    @Test
    @DisplayName("Should send email successfully when enabled")
    void sendEmail_EmailEnabled_SendsEmail() {
        // Given
        String to = "test@example.com";
        String subject = "Test Subject";
        String message = "Test message body";

        // When
        emailService.sendEmail(to, subject, message);

        // Then
        ArgumentCaptor<SimpleMailMessage> emailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(emailCaptor.capture());
        
        SimpleMailMessage sentEmail = emailCaptor.getValue();
        assertEquals(to, sentEmail.getTo()[0]);
        assertEquals(subject, sentEmail.getSubject());
        assertEquals(message, sentEmail.getText());
        assertEquals("noreply@caseobserver.com", sentEmail.getFrom());
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.INFO, "Email sent successfully"), 
                "Should log successful email send");
        assertTrue(logVerification.hasLogContaining(to), 
                "Should log recipient email");
        assertTrue(logVerification.hasLogContaining(subject), 
                "Should log email subject");
    }

    @Test
    @DisplayName("Should not send email when email is disabled")
    void sendEmail_EmailDisabled_DoesNotSendEmail() {
        // Given
        ReflectionTestUtils.setField(emailService, "emailEnabled", false);
        String to = "test@example.com";
        String subject = "Test Subject";
        String message = "Test message body";

        // When
        emailService.sendEmail(to, subject, message);

        // Then
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.DEBUG, "Email sending is disabled"), 
                "Should log that email is disabled");
        assertTrue(logVerification.hasLogContaining(to), 
                "Should log recipient in debug message");
    }

    @Test
    @DisplayName("Should throw exception when recipient is null")
    void sendEmail_NullRecipient_ThrowsException() {
        // Given
        String to = null;
        String subject = "Test Subject";
        String message = "Test message body";

        // When & Then
        EmailService.EmailException exception = assertThrows(
                EmailService.EmailException.class,
                () -> emailService.sendEmail(to, subject, message)
        );
        
        assertEquals("Recipient email address is required", exception.getMessage());
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.WARN, "Cannot send email: recipient address is empty"), 
                "Should log warning about empty recipient");
    }

    @Test
    @DisplayName("Should throw exception when recipient is empty string")
    void sendEmail_EmptyRecipient_ThrowsException() {
        // Given
        String to = "";
        String subject = "Test Subject";
        String message = "Test message body";

        // When & Then
        EmailService.EmailException exception = assertThrows(
                EmailService.EmailException.class,
                () -> emailService.sendEmail(to, subject, message)
        );
        
        assertEquals("Recipient email address is required", exception.getMessage());
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("Should throw exception when recipient is whitespace only")
    void sendEmail_WhitespaceRecipient_ThrowsException() {
        // Given
        String to = "   ";
        String subject = "Test Subject";
        String message = "Test message body";

        // When & Then
        EmailService.EmailException exception = assertThrows(
                EmailService.EmailException.class,
                () -> emailService.sendEmail(to, subject, message)
        );
        
        assertEquals("Recipient email address is required", exception.getMessage());
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("Should throw EmailException when mail sender fails")
    void sendEmail_MailSenderFails_ThrowsEmailException() {
        // Given
        String to = "test@example.com";
        String subject = "Test Subject";
        String message = "Test message body";
        RuntimeException mailException = new RuntimeException("SMTP connection failed");
        doThrow(mailException).when(mailSender).send(any(SimpleMailMessage.class));

        // When & Then
        EmailService.EmailException exception = assertThrows(
                EmailService.EmailException.class,
                () -> emailService.sendEmail(to, subject, message)
        );
        
        assertTrue(exception.getMessage().contains("Failed to send email"));
        assertTrue(exception.getMessage().contains("SMTP connection failed"));
        assertEquals(mailException, exception.getCause());
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.ERROR, "Failed to send email"), 
                "Should log error when email fails");
        assertTrue(logVerification.hasLogContaining(to), 
                "Should log recipient in error");
        assertTrue(logVerification.hasLogContaining("SMTP connection failed"), 
                "Should log error message");
    }

    @Test
    @DisplayName("Should handle authentication failures")
    void sendEmail_AuthenticationFailure_ThrowsEmailException() {
        // Given
        String to = "test@example.com";
        String subject = "Test Subject";
        String message = "Test message body";
        RuntimeException authException = new RuntimeException("535 Authentication failed");
        doThrow(authException).when(mailSender).send(any(SimpleMailMessage.class));

        // When & Then
        EmailService.EmailException exception = assertThrows(
                EmailService.EmailException.class,
                () -> emailService.sendEmail(to, subject, message)
        );
        
        assertTrue(exception.getMessage().contains("Failed to send email"));
        assertEquals(authException, exception.getCause());
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.ERROR, "Failed to send email"), 
                "Should log authentication error");
    }

    @Test
    @DisplayName("Should handle connection timeout")
    void sendEmail_ConnectionTimeout_ThrowsEmailException() {
        // Given
        String to = "test@example.com";
        String subject = "Test Subject";
        String message = "Test message body";
        RuntimeException timeoutException = new RuntimeException("Connection timed out");
        doThrow(timeoutException).when(mailSender).send(any(SimpleMailMessage.class));

        // When & Then
        EmailService.EmailException exception = assertThrows(
                EmailService.EmailException.class,
                () -> emailService.sendEmail(to, subject, message)
        );
        
        assertTrue(exception.getMessage().contains("Failed to send email"));
        assertEquals(timeoutException, exception.getCause());
    }

    @Test
    @DisplayName("Should use configured from email address")
    void sendEmail_UsesConfiguredFromEmail() {
        // Given
        String customFromEmail = "custom@caseobserver.com";
        ReflectionTestUtils.setField(emailService, "fromEmail", customFromEmail);
        String to = "test@example.com";
        String subject = "Test Subject";
        String message = "Test message body";

        // When
        emailService.sendEmail(to, subject, message);

        // Then
        ArgumentCaptor<SimpleMailMessage> emailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(emailCaptor.capture());
        
        SimpleMailMessage sentEmail = emailCaptor.getValue();
        assertEquals(customFromEmail, sentEmail.getFrom());
    }

    @Test
    @DisplayName("Should handle long email messages")
    void sendEmail_LongMessage_SendsSuccessfully() {
        // Given
        String to = "test@example.com";
        String subject = "Test Subject";
        String message = "A".repeat(10000); // 10KB message

        // When
        emailService.sendEmail(to, subject, message);

        // Then
        ArgumentCaptor<SimpleMailMessage> emailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(emailCaptor.capture());
        
        SimpleMailMessage sentEmail = emailCaptor.getValue();
        assertEquals(message, sentEmail.getText());
    }

    @Test
    @DisplayName("Should handle special characters in subject and message")
    void sendEmail_SpecialCharacters_SendsSuccessfully() {
        // Given
        String to = "test@example.com";
        String subject = "Test: Subject with émojis 🎉 & symbols!";
        String message = "Message with special chars: <>&\"' and unicode: 中文 العربية";

        // When
        emailService.sendEmail(to, subject, message);

        // Then
        ArgumentCaptor<SimpleMailMessage> emailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(emailCaptor.capture());
        
        SimpleMailMessage sentEmail = emailCaptor.getValue();
        assertEquals(subject, sentEmail.getSubject());
        assertEquals(message, sentEmail.getText());
    }

    @Test
    @DisplayName("EmailException should preserve cause")
    void emailException_PreservesCause() {
        // Given
        Throwable cause = new RuntimeException("Root cause");
        EmailService.EmailException exception = new EmailService.EmailException("Error message", cause);

        // Then
        assertEquals("Error message", exception.getMessage());
        assertEquals(cause, exception.getCause());
    }

    @Test
    @DisplayName("EmailException should work without cause")
    void emailException_WithoutCause() {
        // Given
        EmailService.EmailException exception = new EmailService.EmailException("Error message");

        // Then
        assertEquals("Error message", exception.getMessage());
        assertNull(exception.getCause());
    }
}

