package ro.signsofter.caseobserver.service;

import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.Notification;
import ro.signsofter.caseobserver.entity.NotificationSettings;
import ro.signsofter.caseobserver.entity.User;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationService {
    
    /**
     * Sends a notification about a new or changed next hearing date.
     * 
     * @param user The user to notify
     * @param courtCase The case with the hearing
     * @param nextHearingDate The new next hearing date (can be null if no upcoming hearing)
     * @param previousHearingDate The previous next hearing date (can be null)
     * @param settings Notification settings for the case
     */
    void sendHearingDateNotification(User user, CourtCase courtCase, LocalDateTime nextHearingDate, LocalDateTime previousHearingDate, NotificationSettings settings);
    
    void sendEmailNotification(User user, CourtCase courtCase, String subject, String message);
    
    void sendSmsNotification(User user, CourtCase courtCase, String message);
    
    List<Notification> getNotificationsForUser(Long userId);
    
    List<Notification> getNotificationsForCase(Long caseId);
    
    void markNotificationAsRead(Long notificationId);
    
    void markNotificationAsUnread(Long notificationId);
}
