package ro.signsofter.caseobserver.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Service for sending email notifications.
 * Uses Spring Mail with SMTP configuration.
 */
@Service
public class EmailService {
    
    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    
    private final JavaMailSender mailSender;
    
    @Value("${spring.mail.from:noreply@caseobserver.com}")
    private String fromEmail;
    
    @Value("${spring.mail.enabled:true}")
    private boolean emailEnabled;
    
    @Autowired
    public EmailService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }
    
    /**
     * Sends a plain text email.
     * 
     * @param to Recipient email address
     * @param subject Email subject
     * @param message Email body (plain text)
     * @throws EmailException if email sending fails
     */
    public void sendEmail(String to, String subject, String message) {
        if (!emailEnabled) {
            log.debug("Email sending is disabled. Would send to: {}, subject: {}", to, subject);
            return;
        }
        
        if (to == null || to.trim().isEmpty()) {
            log.warn("Cannot send email: recipient address is empty");
            throw new EmailException("Recipient email address is required");
        }
        
        try {
            SimpleMailMessage email = new SimpleMailMessage();
            email.setFrom(fromEmail);
            email.setTo(to);
            email.setSubject(subject);
            email.setText(message);
            
            mailSender.send(email);
            log.info("Email sent successfully to: {}, subject: {}", to, subject);
        } catch (Exception e) {
            log.error("Failed to send email to {}: {}", to, e.getMessage(), e);
            throw new EmailException("Failed to send email: " + e.getMessage(), e);
        }
    }
    
    /**
     * Custom exception for email-related errors.
     */
    public static class EmailException extends RuntimeException {
        public EmailException(String message) {
            super(message);
        }
        
        public EmailException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

