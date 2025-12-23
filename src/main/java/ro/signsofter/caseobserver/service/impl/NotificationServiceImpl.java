package ro.signsofter.caseobserver.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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

    @Override
    public void sendHearingDateNotification(User user, CourtCase courtCase, LocalDateTime nextHearingDate, LocalDateTime previousHearingDate, NotificationSettings settings) {
        // Only send if email or SMS is enabled
        if (!settings.getEmailEnabled() && !settings.getSmsEnabled()) {
            log.debug("Email and SMS disabled for case {}, skipping notification", courtCase.getId());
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
        log.info("Hearing date notification sent to user {} for case {}", user.getEmail(), courtCase.getCaseNumber());
    }

    @Override
    public void sendEmailNotification(User user, CourtCase courtCase, String subject, String message) {
        try {
            emailService.sendEmail(user.getEmail(), subject, message);
            log.info("Email notification sent to {} for case {}", user.getEmail(), courtCase.getCaseNumber());
        } catch (EmailService.EmailException e) {
            log.error("Failed to send email notification to {} for case {}: {}", 
                    user.getEmail(), courtCase.getCaseNumber(), e.getMessage(), e);
            // Don't throw exception - notification is still saved to database
            // This allows the system to continue functioning even if email fails
        } catch (Exception e) {
            log.error("Unexpected error sending email notification to {} for case {}: {}", 
                    user.getEmail(), courtCase.getCaseNumber(), e.getMessage(), e);
        }
    }

    @Override
    public void sendSmsNotification(User user, CourtCase courtCase, String message) {
        // TODO: Implement actual SMS sending using SMS service provider
        // For now, just log the SMS that would be sent
        System.out.println("=== SMS NOTIFICATION ===");
        System.out.println("To: " + user.getUsername()); // Assuming username is phone number
        System.out.println("Message: " + message);
        System.out.println("========================");
        
        // In production, integrate with SMS service like Twilio, AWS SNS, etc.
        // Example:
        // smsService.sendSms(user.getPhoneNumber(), message);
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
            // Add a readAt field to Notification entity if needed
            notificationRepository.save(notification);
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
        message.append("View full case details: [Your App URL]/cases/").append(courtCase.getId()).append("\n");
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
