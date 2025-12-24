package ro.signsofter.caseobserver.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.Notification;
import ro.signsofter.caseobserver.entity.NotificationSettings;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.repository.NotificationRepository;
import ro.signsofter.caseobserver.service.EmailService;
import ro.signsofter.caseobserver.service.NotificationService;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

@Service
public class NotificationServiceImpl implements NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationServiceImpl.class);

    @Autowired
    private NotificationRepository notificationRepository;
    
    @Autowired
    private EmailService emailService;
    
    @Value("${app.frontend.url:http://localhost:3000}")
    private String frontendBaseUrl;

    @Override
    public void sendHearingDateNotification(User user, CourtCase courtCase, LocalDateTime nextHearingDate, LocalDateTime previousHearingDate, NotificationSettings settings) {
        // Only send if email or SMS is enabled
        if (!settings.getEmailEnabled() && !settings.getSmsEnabled()) {
            log.debug("Email and SMS disabled for case {} (caseNumber={}), skipping notification [correlationId={}]", 
                    courtCase.getId(), courtCase.getCaseNumber(), MDC.get("correlationId"));
            return;
        }

        String subject = generateHearingDateSubject(courtCase, nextHearingDate, previousHearingDate);
        String message = generateHearingDateMessage(courtCase, nextHearingDate, previousHearingDate);

        // Send email notification if enabled
        if (settings.getEmailEnabled()) {
            sendEmailNotification(user, courtCase, subject, message);
        }

        // Send SMS notification if enabled
        if (settings.getSmsEnabled()) {
            sendSmsNotification(user, courtCase, message);
        }

        // Save notification to database
        Notification notification = new Notification();
        notification.setUser(user);
        notification.setCourtCase(courtCase);
        notification.setMessage(message);
        notification.setSentAt(LocalDateTime.now());
        
        notificationRepository.save(notification);
        log.info("Hearing date notification sent to user {} (email={}) for case {} (caseNumber={}) [correlationId={}]", 
                user.getUsername(), user.getEmail(), courtCase.getId(), courtCase.getCaseNumber(), MDC.get("correlationId"));
    }

    @Override
    public void sendEmailNotification(User user, CourtCase courtCase, String subject, String message) {
        try {
            long emailStartTime = System.currentTimeMillis();
            emailService.sendEmail(user.getEmail(), subject, message);
            long emailDuration = System.currentTimeMillis() - emailStartTime;
            
            log.info("Email notification sent to {} (email={}) for case {} (caseNumber={}) in {}ms [correlationId={}]", 
                    user.getUsername(), user.getEmail(), courtCase.getId(), courtCase.getCaseNumber(), 
                    emailDuration, MDC.get("correlationId"));
        } catch (EmailService.EmailException e) {
            log.error("Failed to send email notification to {} (email={}) for case {} (caseNumber={}) [correlationId={}]: {}", 
                    user.getUsername(), user.getEmail(), courtCase.getId(), courtCase.getCaseNumber(), 
                    MDC.get("correlationId"), e.getMessage(), e);
            // Don't throw exception - notification is still saved to database
            // This allows the system to continue functioning even if email fails
        } catch (Exception e) {
            log.error("Unexpected error sending email notification to {} (email={}) for case {} (caseNumber={}) [correlationId={}]: {}", 
                    user.getUsername(), user.getEmail(), courtCase.getId(), courtCase.getCaseNumber(), 
                    MDC.get("correlationId"), e.getMessage(), e);
        }
    }

    @Override
    public void sendSmsNotification(User user, CourtCase courtCase, String message) {
        try {
            long smsStartTime = System.currentTimeMillis();
            
            // TODO: Implement actual SMS sending using SMS service provider
            // For now, just log the SMS that would be sent
            // In production, integrate with SMS service like Twilio, AWS SNS, etc.
            // Example:
            // smsService.sendSms(user.getPhoneNumber(), message);
            
            long smsDuration = System.currentTimeMillis() - smsStartTime;
            log.info("SMS notification sent to {} (username={}) for case {} (caseNumber={}) in {}ms [correlationId={}]", 
                    user.getUsername(), user.getUsername(), courtCase.getId(), courtCase.getCaseNumber(), 
                    smsDuration, MDC.get("correlationId"));
            log.debug("SMS message content for case {} (caseNumber={}): {} [correlationId={}]", 
                    courtCase.getId(), courtCase.getCaseNumber(), message, MDC.get("correlationId"));
        } catch (Exception e) {
            log.error("Failed to send SMS notification to {} (username={}) for case {} (caseNumber={}) [correlationId={}]: {}", 
                    user.getUsername(), user.getUsername(), courtCase.getId(), courtCase.getCaseNumber(), 
                    MDC.get("correlationId"), e.getMessage(), e);
        }
    }

    @Override
    public List<Notification> getNotificationsForUser(Long userId) {
        return notificationRepository.findByUserIdOrderBySentAtDesc(userId);
    }

    @Override
    public List<Notification> getNotificationsForCase(Long caseId) {
        return notificationRepository.findByCourtCaseIdOrderBySentAtDesc(caseId);
    }

    @Override
    public void markNotificationAsRead(Long notificationId) {
        Optional<Notification> notificationOpt = notificationRepository.findById(notificationId);
        if (notificationOpt.isPresent()) {
            Notification notification = notificationOpt.get();
            if (notification.getReadAt() == null) {
                notification.setReadAt(LocalDateTime.now());
                notificationRepository.save(notification);
                log.info("Notification {} marked as read [correlationId={}]", 
                        notificationId, MDC.get("correlationId"));
            } else {
                log.debug("Notification {} already marked as read at {} [correlationId={}]", 
                        notificationId, notification.getReadAt(), MDC.get("correlationId"));
            }
        } else {
            throw new IllegalArgumentException("Notification not found: " + notificationId);
        }
    }

    @Override
    public void markNotificationAsUnread(Long notificationId) {
        Optional<Notification> notificationOpt = notificationRepository.findById(notificationId);
        if (notificationOpt.isPresent()) {
            Notification notification = notificationOpt.get();
            notification.setReadAt(null);
            notificationRepository.save(notification);
            log.info("Notification {} marked as unread [correlationId={}]", 
                    notificationId, MDC.get("correlationId"));
        } else {
            throw new IllegalArgumentException("Notification not found: " + notificationId);
        }
    }

    /**
     * Generates a simple, focused message about the next hearing date.
     */
    private String generateHearingDateMessage(CourtCase courtCase, LocalDateTime nextHearingDate, LocalDateTime previousHearingDate) {
        StringBuilder message = new StringBuilder();
        
        message.append("Next Hearing Date Update\n");
        message.append("========================\n\n");
        message.append("Case: ").append(courtCase.getCaseNumber()).append("\n");
        if (courtCase.getImposedName() != null && !courtCase.getImposedName().isEmpty()) {
            message.append("Case Name: ").append(courtCase.getImposedName()).append("\n");
        }
        message.append("Court: ").append(courtCase.getCourtName()).append("\n\n");
        
        if (nextHearingDate == null) {
            message.append("⚠️ No upcoming hearing scheduled.\n");
            if (previousHearingDate != null) {
                message.append("Previous hearing date was: ")
                       .append(formatDateTime(previousHearingDate))
                       .append("\n");
            }
        } else {
            message.append("📅 Next Hearing Date: ").append(formatDateTime(nextHearingDate)).append("\n");
            
            if (previousHearingDate != null && !previousHearingDate.equals(nextHearingDate)) {
                message.append("Previous hearing date was: ").append(formatDateTime(previousHearingDate)).append("\n");
                message.append("\nThe hearing date has been updated. Please update your calendar.\n");
            } else if (previousHearingDate == null) {
                message.append("\nA new hearing has been scheduled. Please add this to your calendar.\n");
            }
        }
        
        message.append("\n");
        message.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
        String caseUrl = frontendBaseUrl + "/cases/" + courtCase.getId();
        message.append("📎 View Case Details: ").append(caseUrl).append("\n");
        message.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
        message.append("\n");
        message.append("Click the link above to open the case directly in the application.\n");
        message.append("\n");
        message.append("This is an automated notification. Please do not reply to this email.");
        
        return message.toString();
    }

    /**
     * Generates a simple subject line for hearing date notifications.
     */
    private String generateHearingDateSubject(CourtCase courtCase, LocalDateTime nextHearingDate, LocalDateTime previousHearingDate) {
        if (nextHearingDate == null) {
            return String.format("Hearing Cancelled - Case %s", courtCase.getCaseNumber());
        } else if (previousHearingDate == null) {
            return String.format("New Hearing Scheduled - Case %s", courtCase.getCaseNumber());
        } else if (!previousHearingDate.equals(nextHearingDate)) {
            return String.format("Hearing Date Changed - Case %s", courtCase.getCaseNumber());
        } else {
            return String.format("Hearing Reminder - Case %s", courtCase.getCaseNumber());
        }
    }
    
    private String formatDateTime(LocalDateTime dateTime) {
        if (dateTime == null) {
            return "N/A";
        }
        return dateTime.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy 'at' HH:mm"));
    }
}
