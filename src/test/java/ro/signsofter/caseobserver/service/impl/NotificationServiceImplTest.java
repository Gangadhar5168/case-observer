package ro.signsofter.caseobserver.service.impl;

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
import org.slf4j.MDC;
import ro.signsofter.caseobserver.testutil.LogVerificationHelper;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.Notification;
import ro.signsofter.caseobserver.entity.NotificationSettings;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.repository.NotificationRepository;
import ro.signsofter.caseobserver.service.EmailService;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for NotificationServiceImpl focusing on hearing date notifications.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Notification Service Tests")
class NotificationServiceImplTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private EmailService emailService;

    @InjectMocks
    private NotificationServiceImpl notificationService;

    private User testUser;
    private CourtCase testCase;
    private NotificationSettings testSettings;
    private LogVerificationHelper logVerification;

    @BeforeEach
    void setUp() {
        // Setup log verification
        logVerification = new LogVerificationHelper(NotificationServiceImpl.class);
        MDC.put("correlationId", "test-correlation-id");
        testUser = new User();
        testUser.setId(1L);
        testUser.setUsername("lawyer1");
        testUser.setEmail("lawyer1@example.com");

        testCase = new CourtCase();
        testCase.setId(1L);
        testCase.setCaseNumber("1234/2024");
        testCase.setImposedName("Test Case");
        testCase.setCourtName("JudecatoriaCRAIOVA");

        testSettings = new NotificationSettings();
        testSettings.setId(1L);
        testSettings.setCourtCase(testCase);
        testSettings.setEmailEnabled(true);
        testSettings.setSmsEnabled(false);
        testSettings.setNotifyOnHearingChanges(true);
    }
    
    @AfterEach
    void tearDown() {
        logVerification.cleanup();
        MDC.clear();
    }

    @Test
    @DisplayName("Should send email notification when email is enabled")
    void sendHearingDateNotification_EmailEnabled_SendsEmail() {
        // Given
        LocalDateTime nextHearingDate = LocalDateTime.now().plusDays(1);
        LocalDateTime previousHearingDate = null;

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, previousHearingDate, testSettings
        );

        // Then
        verify(emailService).sendEmail(
            eq(testUser.getEmail()),
            anyString(), // subject
            anyString()  // message
        );
        verify(notificationRepository).save(any(Notification.class));
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.INFO, "Email notification sent"), 
                "Should log email notification sent");
        assertTrue(logVerification.hasLog(Level.INFO, "Hearing date notification sent"), 
                "Should log hearing date notification sent");
        assertTrue(logVerification.hasLogContaining(testUser.getEmail()), 
                "Should log user email");
        assertTrue(logVerification.hasLogContaining(testCase.getCaseNumber()), 
                "Should log case number");
        assertTrue(logVerification.hasLogContaining("correlationId"), 
                "Should include correlation ID");
    }

    @Test
    @DisplayName("Should not send email when email is disabled")
    void sendHearingDateNotification_EmailDisabled_DoesNotSendEmail() {
        // Given
        testSettings.setEmailEnabled(false);
        testSettings.setSmsEnabled(false);
        LocalDateTime nextHearingDate = LocalDateTime.now().plusDays(1);

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, null, testSettings
        );

        // Then
        verify(emailService, never()).sendEmail(anyString(), anyString(), anyString());
        verify(notificationRepository, never()).save(any(Notification.class));
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.DEBUG, "Email and SMS disabled"), 
                "Should log that notifications are disabled");
        assertFalse(logVerification.hasLog(Level.INFO, "Email notification sent"), 
                "Should NOT log email sent when disabled");
    }

    @Test
    @DisplayName("Should save notification to database when sent")
    void sendHearingDateNotification_SavesNotificationToDatabase() {
        // Given
        LocalDateTime nextHearingDate = LocalDateTime.now().plusDays(1);
        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, null, testSettings
        );

        // Then
        verify(notificationRepository).save(notificationCaptor.capture());
        Notification savedNotification = notificationCaptor.getValue();
        
        assertNotNull(savedNotification);
        assertEquals(testUser, savedNotification.getUser());
        assertEquals(testCase, savedNotification.getCourtCase());
        assertNotNull(savedNotification.getMessage());
        assertNotNull(savedNotification.getSentAt());
    }

    @Test
    @DisplayName("Should generate correct subject for new hearing")
    void sendHearingDateNotification_NewHearing_GeneratesCorrectSubject() {
        // Given
        LocalDateTime nextHearingDate = LocalDateTime.now().plusDays(1);
        LocalDateTime previousHearingDate = null; // New hearing
        ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, previousHearingDate, testSettings
        );

        // Then
        verify(emailService).sendEmail(
            anyString(),
            subjectCaptor.capture(),
            anyString()
        );
        
        String subject = subjectCaptor.getValue();
        assertTrue(subject.contains("New Hearing Scheduled"));
        assertTrue(subject.contains(testCase.getCaseNumber()));
    }

    @Test
    @DisplayName("Should generate correct subject for changed hearing date")
    void sendHearingDateNotification_ChangedHearing_GeneratesCorrectSubject() {
        // Given
        LocalDateTime previousHearingDate = LocalDateTime.now().plusDays(1);
        LocalDateTime nextHearingDate = LocalDateTime.now().plusDays(2);
        ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, previousHearingDate, testSettings
        );

        // Then
        verify(emailService).sendEmail(
            anyString(),
            subjectCaptor.capture(),
            anyString()
        );
        
        String subject = subjectCaptor.getValue();
        assertTrue(subject.contains("Hearing Date Changed"));
        assertTrue(subject.contains(testCase.getCaseNumber()));
    }

    @Test
    @DisplayName("Should generate correct subject for cancelled hearing")
    void sendHearingDateNotification_CancelledHearing_GeneratesCorrectSubject() {
        // Given
        LocalDateTime previousHearingDate = LocalDateTime.now().plusDays(1);
        LocalDateTime nextHearingDate = null; // Cancelled
        ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, previousHearingDate, testSettings
        );

        // Then
        verify(emailService).sendEmail(
            anyString(),
            subjectCaptor.capture(),
            anyString()
        );
        
        String subject = subjectCaptor.getValue();
        assertTrue(subject.contains("Hearing Cancelled"));
        assertTrue(subject.contains(testCase.getCaseNumber()));
    }

    @Test
    @DisplayName("Should include case details in notification message")
    void sendHearingDateNotification_MessageContainsCaseDetails() {
        // Given
        LocalDateTime nextHearingDate = LocalDateTime.now().plusDays(1);
        ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, null, testSettings
        );

        // Then
        verify(emailService).sendEmail(
            anyString(),
            anyString(),
            messageCaptor.capture()
        );
        
        String message = messageCaptor.getValue();
        assertTrue(message.contains(testCase.getCaseNumber()));
        assertTrue(message.contains(testCase.getCourtName()));
        if (testCase.getImposedName() != null) {
            assertTrue(message.contains(testCase.getImposedName()));
        }
        // Verify case URL is included
        assertTrue(message.contains("/cases/" + testCase.getId()), 
                "Email should contain case URL");
        assertTrue(message.contains("View Case Details"), 
                "Email should contain 'View Case Details' text");
    }

    @Test
    @DisplayName("Should include hearing date in notification message")
    void sendHearingDateNotification_MessageContainsHearingDate() {
        // Given
        LocalDateTime nextHearingDate = LocalDateTime.of(2024, 6, 25, 10, 0);
        ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, null, testSettings
        );

        // Then
        verify(emailService).sendEmail(
            anyString(),
            anyString(),
            messageCaptor.capture()
        );
        
        String message = messageCaptor.getValue();
        assertTrue(message.contains("2024") || message.contains("June") || message.contains("25"));
    }

    @Test
    @DisplayName("Should handle email service errors gracefully")
    void sendHearingDateNotification_EmailServiceError_StillSavesNotification() {
        // Given
        LocalDateTime nextHearingDate = LocalDateTime.now().plusDays(1);
        doThrow(new EmailService.EmailException("SMTP error"))
            .when(emailService).sendEmail(anyString(), anyString(), anyString());

        // When
        notificationService.sendHearingDateNotification(
            testUser, testCase, nextHearingDate, null, testSettings
        );

        // Then - notification should still be saved even if email fails
        verify(notificationRepository).save(any(Notification.class));
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.ERROR, "Failed to send email notification"), 
                "Should log email failure");
        assertTrue(logVerification.hasLogContaining("SMTP error"), 
                "Should log error message");
        assertTrue(logVerification.hasLogContaining(testUser.getEmail()), 
                "Should log user email in error");
    }

    @Test
    @DisplayName("Should get notifications for user")
    void getNotificationsForUser_ReturnsUserNotifications() {
        // Given
        when(notificationRepository.findByUserIdOrderBySentAtDesc(1L))
            .thenReturn(java.util.Collections.emptyList());

        // When
        var result = notificationService.getNotificationsForUser(1L);

        // Then
        assertNotNull(result);
        verify(notificationRepository).findByUserIdOrderBySentAtDesc(1L);
    }

    @Test
    @DisplayName("Should get notifications for case")
    void getNotificationsForCase_ReturnsCaseNotifications() {
        // Given
        when(notificationRepository.findByCourtCaseIdOrderBySentAtDesc(1L))
            .thenReturn(java.util.Collections.emptyList());

        // When
        var result = notificationService.getNotificationsForCase(1L);

        // Then
        assertNotNull(result);
        verify(notificationRepository).findByCourtCaseIdOrderBySentAtDesc(1L);
    }

    @Test
    @DisplayName("Should mark notification as read")
    void markNotificationAsRead_UpdatesNotification() {
        // Given
        Notification notification = new Notification();
        notification.setId(1L);
        notification.setReadAt(null); // Initially unread
        when(notificationRepository.findById(1L)).thenReturn(Optional.of(notification));

        // When
        notificationService.markNotificationAsRead(1L);

        // Then
        verify(notificationRepository).findById(1L);
        verify(notificationRepository).save(notification);
        assertNotNull(notification.getReadAt(), "readAt should be set");
        assertTrue(notification.isRead(), "Notification should be marked as read");
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.INFO, "Notification 1 marked as read"), 
                "Should log notification marked as read");
    }

    @Test
    @DisplayName("Should not update readAt if notification already read")
    void markNotificationAsRead_AlreadyRead_DoesNotUpdate() {
        // Given
        LocalDateTime existingReadAt = LocalDateTime.now().minusHours(1);
        Notification notification = new Notification();
        notification.setId(1L);
        notification.setReadAt(existingReadAt); // Already read
        when(notificationRepository.findById(1L)).thenReturn(Optional.of(notification));

        // When
        notificationService.markNotificationAsRead(1L);

        // Then
        verify(notificationRepository).findById(1L);
        verify(notificationRepository, never()).save(notification); // Should not save if already read
        assertEquals(existingReadAt, notification.getReadAt(), "readAt should not change");
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.DEBUG, "already marked as read"), 
                "Should log that notification is already read");
    }

    @Test
    @DisplayName("Should throw exception when notification not found for read")
    void markNotificationAsRead_NotificationNotFound_ThrowsException() {
        // Given
        when(notificationRepository.findById(1L)).thenReturn(Optional.empty());

        // When & Then
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, 
                () -> notificationService.markNotificationAsRead(1L));
        
        assertEquals("Notification not found: 1", exception.getMessage());
        verify(notificationRepository).findById(1L);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should mark notification as unread")
    void markNotificationAsUnread_UpdatesNotification() {
        // Given
        Notification notification = new Notification();
        notification.setId(1L);
        notification.setReadAt(LocalDateTime.now()); // Initially read
        when(notificationRepository.findById(1L)).thenReturn(Optional.of(notification));

        // When
        notificationService.markNotificationAsUnread(1L);

        // Then
        verify(notificationRepository).findById(1L);
        verify(notificationRepository).save(notification);
        assertNull(notification.getReadAt(), "readAt should be set to null");
        assertFalse(notification.isRead(), "Notification should be marked as unread");
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.INFO, "Notification 1 marked as unread"), 
                "Should log notification marked as unread");
    }

    @Test
    @DisplayName("Should mark unread notification as unread (idempotent)")
    void markNotificationAsUnread_AlreadyUnread_StillSaves() {
        // Given
        Notification notification = new Notification();
        notification.setId(1L);
        notification.setReadAt(null); // Already unread
        when(notificationRepository.findById(1L)).thenReturn(Optional.of(notification));

        // When
        notificationService.markNotificationAsUnread(1L);

        // Then
        verify(notificationRepository).findById(1L);
        verify(notificationRepository).save(notification); // Should still save (idempotent)
        assertNull(notification.getReadAt(), "readAt should remain null");
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.INFO, "Notification 1 marked as unread"), 
                "Should log notification marked as unread");
    }

    @Test
    @DisplayName("Should throw exception when notification not found for unread")
    void markNotificationAsUnread_NotificationNotFound_ThrowsException() {
        // Given
        when(notificationRepository.findById(1L)).thenReturn(Optional.empty());

        // When & Then
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, 
                () -> notificationService.markNotificationAsUnread(1L));
        
        assertEquals("Notification not found: 1", exception.getMessage());
        verify(notificationRepository).findById(1L);
        verify(notificationRepository, never()).save(any());
    }
}

