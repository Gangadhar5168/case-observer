package ro.signsofter.caseobserver.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.Notification;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.security.JwtService;
import ro.signsofter.caseobserver.service.CaseMonitoringService;
import ro.signsofter.caseobserver.service.NotificationService;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@WebMvcTest(controllers = MonitoringController.class)
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("Monitoring Controller Tests")
class MonitoringControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CaseMonitoringService caseMonitoringService;

    @MockBean
    private NotificationService notificationService;

    @MockBean
    private JwtService jwtService;

    private User testUser;
    private CourtCase testCase;
    private Notification testNotification;

    @BeforeEach
    void setUp() {
        // Mock SecurityContext for authenticated endpoints
        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("testuser");
        
        SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.getAuthentication()).thenReturn(auth);
        SecurityContextHolder.setContext(securityContext);

        // Setup test data
        testUser = new User();
        testUser.setId(1L);
        testUser.setUsername("testuser");
        testUser.setEmail("test@example.com");

        testCase = new CourtCase();
        testCase.setId(1L);
        testCase.setCaseNumber("1234/2024");
        testCase.setCourtName("Test Court");

        testNotification = new Notification();
        testNotification.setId(1L);
        testNotification.setUser(testUser);
        testNotification.setCourtCase(testCase);
        testNotification.setMessage("Test notification message");
        testNotification.setSentAt(LocalDateTime.now());
        testNotification.setReadAt(null); // Unread
    }

    @Test
    @DisplayName("POST /notifications/{id}/read - Should mark notification as read successfully")
    void markNotificationAsRead_Returns200_OnSuccess() throws Exception {
        // Given
        Long notificationId = 1L;
        doNothing().when(notificationService).markNotificationAsRead(notificationId);

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.post("/api/monitoring/notifications/{notificationId}/read", notificationId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.message").value("Notification marked as read"))
                .andExpect(jsonPath("$.data").isEmpty());

        verify(notificationService).markNotificationAsRead(notificationId);
    }

    @Test
    @DisplayName("POST /notifications/{id}/read - Should return 400 when notification not found")
    void markNotificationAsRead_Returns400_WhenNotFound() throws Exception {
        // Given
        Long notificationId = 999L;
        doThrow(new IllegalArgumentException("Notification not found: 999"))
                .when(notificationService).markNotificationAsRead(notificationId);

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.post("/api/monitoring/notifications/{notificationId}/read", notificationId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.result").value("ERROR"))
                .andExpect(jsonPath("$.message").value("Notification not found: 999"));

        verify(notificationService).markNotificationAsRead(notificationId);
    }

    @Test
    @DisplayName("POST /notifications/{id}/unread - Should mark notification as unread successfully")
    void markNotificationAsUnread_Returns200_OnSuccess() throws Exception {
        // Given
        Long notificationId = 1L;
        doNothing().when(notificationService).markNotificationAsUnread(notificationId);

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.post("/api/monitoring/notifications/{notificationId}/unread", notificationId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.message").value("Notification marked as unread"))
                .andExpect(jsonPath("$.data").isEmpty());

        verify(notificationService).markNotificationAsUnread(notificationId);
    }

    @Test
    @DisplayName("POST /notifications/{id}/unread - Should return 400 when notification not found")
    void markNotificationAsUnread_Returns400_WhenNotFound() throws Exception {
        // Given
        Long notificationId = 999L;
        doThrow(new IllegalArgumentException("Notification not found: 999"))
                .when(notificationService).markNotificationAsUnread(notificationId);

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.post("/api/monitoring/notifications/{notificationId}/unread", notificationId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.result").value("ERROR"))
                .andExpect(jsonPath("$.message").value("Notification not found: 999"));

        verify(notificationService).markNotificationAsUnread(notificationId);
    }

    @Test
    @DisplayName("GET /notifications - Should return user notifications with read status")
    void getUserNotifications_Returns200_WithNotifications() throws Exception {
        // Given
        Notification readNotification = new Notification();
        readNotification.setId(2L);
        readNotification.setUser(testUser);
        readNotification.setCourtCase(testCase);
        readNotification.setMessage("Read notification");
        readNotification.setSentAt(LocalDateTime.now().minusHours(1));
        readNotification.setReadAt(LocalDateTime.now().minusMinutes(30)); // Read

        List<Notification> notifications = Arrays.asList(testNotification, readNotification);
        when(notificationService.getNotificationsForUser(3L)).thenReturn(notifications);

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.get("/api/monitoring/notifications")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.message").value("Notifications retrieved successfully"))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].read").value(false))
                .andExpect(jsonPath("$.data[0].readAt").isEmpty())
                .andExpect(jsonPath("$.data[1].id").value(2))
                .andExpect(jsonPath("$.data[1].read").value(true))
                .andExpect(jsonPath("$.data[1].readAt").exists())
                .andExpect(jsonPath("$.data[0].caseNumber").value("1234/2024"))
                .andExpect(jsonPath("$.data[0].caseId").value(1));

        verify(notificationService).getNotificationsForUser(3L);
    }

    @Test
    @DisplayName("GET /notifications - Should return empty list when no notifications")
    void getUserNotifications_Returns200_WithEmptyList() throws Exception {
        // Given
        when(notificationService.getNotificationsForUser(3L)).thenReturn(Collections.emptyList());

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.get("/api/monitoring/notifications")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));

        verify(notificationService).getNotificationsForUser(3L);
    }

    @Test
    @DisplayName("GET /notifications/cases/{caseId} - Should return case notifications with read status")
    void getCaseNotifications_Returns200_WithNotifications() throws Exception {
        // Given
        Long caseId = 1L;
        List<Notification> notifications = Collections.singletonList(testNotification);
        when(notificationService.getNotificationsForCase(caseId)).thenReturn(notifications);

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.get("/api/monitoring/notifications/cases/{caseId}", caseId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.message").value("Case notifications retrieved successfully"))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].read").value(false))
                .andExpect(jsonPath("$.data[0].readAt").isEmpty())
                .andExpect(jsonPath("$.data[0].caseNumber").value("1234/2024"))
                .andExpect(jsonPath("$.data[0].caseId").value(1));

        verify(notificationService).getNotificationsForCase(caseId);
    }

    @Test
    @DisplayName("GET /notifications/cases/{caseId} - Should return empty list when no notifications")
    void getCaseNotifications_Returns200_WithEmptyList() throws Exception {
        // Given
        Long caseId = 1L;
        when(notificationService.getNotificationsForCase(caseId)).thenReturn(Collections.emptyList());

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.get("/api/monitoring/notifications/cases/{caseId}", caseId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.result").value("SUCCESS"))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));

        verify(notificationService).getNotificationsForCase(caseId);
    }

    @Test
    @DisplayName("GET /notifications - Should handle service errors gracefully")
    void getUserNotifications_Returns400_OnServiceError() throws Exception {
        // Given
        when(notificationService.getNotificationsForUser(3L))
                .thenThrow(new RuntimeException("Database error"));

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.get("/api/monitoring/notifications")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.result").value("ERROR"))
                .andExpect(jsonPath("$.message").value("Database error"));

        verify(notificationService).getNotificationsForUser(3L);
    }

    @Test
    @DisplayName("GET /notifications/cases/{caseId} - Should handle service errors gracefully")
    void getCaseNotifications_Returns400_OnServiceError() throws Exception {
        // Given
        Long caseId = 1L;
        when(notificationService.getNotificationsForCase(caseId))
                .thenThrow(new RuntimeException("Database error"));

        // When & Then
        mockMvc.perform(MockMvcRequestBuilders.get("/api/monitoring/notifications/cases/{caseId}", caseId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.result").value("ERROR"))
                .andExpect(jsonPath("$.message").value("Database error"));

        verify(notificationService).getNotificationsForCase(caseId);
    }
}

