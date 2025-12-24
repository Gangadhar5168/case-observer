package ro.signsofter.caseobserver.service.impl;

import ch.qos.logback.classic.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import ro.signsofter.caseobserver.testutil.LogVerificationHelper;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.NotificationSettings;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.entity.UserCase;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import ro.signsofter.caseobserver.external.dto.caseResponse.CaseDetailsDto;
import ro.signsofter.caseobserver.external.dto.caseResponse.HearingDto;
import ro.signsofter.caseobserver.repository.CourtCaseRepository;
import ro.signsofter.caseobserver.repository.NotificationSettingsRepository;
import ro.signsofter.caseobserver.repository.UserCaseRepository;
import ro.signsofter.caseobserver.entity.Hearing;
import ro.signsofter.caseobserver.service.NotificationService;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CaseMonitoringServiceImplTest {

    @Mock
    private NotificationSettingsRepository notificationSettingsRepository;
    
    @Mock
    private CourtCaseRepository courtCaseRepository;
    
    @Mock
    private UserCaseRepository userCaseRepository;
    
    @Mock
    private NotificationService notificationService;
    
    @Mock
    private ro.signsofter.caseobserver.external.PortalQueryService portalQueryService;

    @InjectMocks
    private CaseMonitoringServiceImpl caseMonitoringService;

    private CourtCase testCase;
    private NotificationSettings testSettings;
    private User testUser;
    private UserCase testUserCase;
    private CaseDetailsDto testCaseDetails;
    private LogVerificationHelper logVerification;

    @BeforeEach
    void setUp() {
        // Setup log verification
        logVerification = new LogVerificationHelper(CaseMonitoringServiceImpl.class);
        // Set correlation ID for tests
        MDC.put("correlationId", "test-correlation-id");
        // Setup test case
        testCase = new CourtCase();
        testCase.setId(1L);
        testCase.setCaseNumber("12345/2025");
        testCase.setCourtName("TRIBUNALUL_BUCURESTI");
        testCase.setStatus("Fond");
        testCase.setMonitoringEnabled(true);
        testCase.setHearings(new java.util.ArrayList<>());

        // Setup test user
        testUser = new User();
        testUser.setId(1L);
        testUser.setUsername("testuser");
        testUser.setEmail("test@example.com");

        // Setup test user case
        testUserCase = new UserCase();
        testUserCase.setUser(testUser);
        testUserCase.setCourtCase(testCase);

        // Setup test notification settings
        testSettings = new NotificationSettings();
        testSettings.setId(1L);
        testSettings.setCourtCase(testCase);
        testSettings.setNotificationIntervalMinutes(60);
        testSettings.setEmailEnabled(true);
        testSettings.setSmsEnabled(false);
        testSettings.setNotifyOnStatusChanges(true);
        testSettings.setNotifyOnHearingChanges(true);
        testSettings.setNotifyOnPartyChanges(true);
        testSettings.setNotifyOnProceduralStageChanges(true);
        testSettings.setLastCheckedAt(LocalDateTime.now().minusHours(1));
        testSettings.setNextCheckAt(LocalDateTime.now().minusMinutes(30));

        // Setup test case details
        testCaseDetails = new CaseDetailsDto();
        testCaseDetails.setNumber("12345/2025");
        testCaseDetails.setInstitution("TRIBUNALUL_BUCURESTI");
        testCaseDetails.setProceduralStage("Procedura");
        testCaseDetails.setCaseCategory("Civil");
        testCaseDetails.setSubject("Contract dispute");
        testCaseDetails.setDepartment("Civil");
        testCaseDetails.setHearings(Collections.emptyList());
        testCaseDetails.setParties(Collections.emptyList());
    }
    
    @AfterEach
    void tearDown() {
        logVerification.cleanup();
        MDC.clear();
    }

    @Test
    void testStartMonitoringCase() {
        // Given
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.empty());
        when(notificationSettingsRepository.save(any(NotificationSettings.class))).thenReturn(testSettings);

        // When
        caseMonitoringService.startMonitoringCase(1L, 120);

        // Then
        verify(courtCaseRepository).findById(1L);
        verify(courtCaseRepository).save(testCase);
        verify(notificationSettingsRepository).save(any(NotificationSettings.class));
        assertTrue(testCase.getMonitoringEnabled());
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.INFO, "Started monitoring case"), 
                "Should log monitoring start");
        assertTrue(logVerification.hasLogContaining("120"), 
                "Should log notification interval");
    }

    @Test
    void testStopMonitoringCase() {
        // Given
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));

        // When
        caseMonitoringService.stopMonitoringCase(1L);

        // Then
        verify(courtCaseRepository).findById(1L);
        verify(courtCaseRepository).save(testCase);
        assertFalse(testCase.getMonitoringEnabled());
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.INFO, "Stopped monitoring case"), 
                "Should log monitoring stop");
    }

    @Test
    void testCheckCaseForUpdates_WithHearingDateChange() throws PortalQueryException {
        // Given: Case has no future hearings, portal has a new future hearing
        testCase.setHearings(new java.util.ArrayList<>());
        
        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1);
        HearingDto newHearing = new HearingDto();
        newHearing.setDate(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        newHearing.setTime(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        testCaseDetails.setHearings(Arrays.asList(newHearing));
        
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(testCaseDetails);

        // When
        boolean changeDetected = caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should send hearing date notification
        assertTrue(changeDetected, "Change should be detected");
        verify(courtCaseRepository).findById(1L);
        verify(notificationSettingsRepository).findByCourtCaseId(1L);
        verify(notificationService).sendHearingDateNotification(
            eq(testUser), 
            eq(testCase), 
            any(LocalDateTime.class), // new hearing date
            isNull(), // previous hearing date (null for new hearing)
            eq(testSettings)
        );
        verify(notificationSettingsRepository).save(testSettings);
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.DEBUG, "Checking case"), 
                "Should log case check start");
        assertTrue(logVerification.hasLog(Level.DEBUG, "Portal data fetched"), 
                "Should log portal fetch completion");
        assertTrue(logVerification.hasLog(Level.INFO, "Hearing change detected"), 
                "Should log change detection");
        assertTrue(logVerification.hasLog(Level.INFO, "Notified"), 
                "Should log user notification count");
        assertTrue(logVerification.hasLog(Level.DEBUG, "Completed check"), 
                "Should log case check completion");
        assertTrue(logVerification.hasLogContaining("correlationId"), 
                "Should include correlation ID in logs");
    }

    @Test
    void testCheckCaseForUpdates_NoHearingChanges() throws PortalQueryException {
        // Given: Case and portal have same future hearing (no change)
        // Normalize to minute precision to match portal format (portal only has minute precision)
        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1)
                .withSecond(0)
                .withNano(0);
        Hearing existingHearing = new Hearing();
        existingHearing.setHearingDate(tomorrow);
        testCase.setHearings(new java.util.ArrayList<>(Arrays.asList(existingHearing)));
        
        HearingDto sameHearing = new HearingDto();
        sameHearing.setDate(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        sameHearing.setTime(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        testCaseDetails.setHearings(Arrays.asList(sameHearing));
        
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(testCaseDetails);

        // When
        boolean changeDetected = caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should NOT send notification (no change detected)
        assertFalse(changeDetected, "No change should be detected");
        verify(courtCaseRepository).findById(1L);
        verify(notificationSettingsRepository).findByCourtCaseId(1L);
        verify(notificationService, never()).sendHearingDateNotification(any(), any(), any(), any(), any());
        verify(notificationSettingsRepository).save(testSettings);
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.DEBUG, "Checking case"), 
                "Should log case check start");
        assertTrue(logVerification.hasLog(Level.DEBUG, "No hearing change detected"), 
                "Should log no change detected");
        assertTrue(logVerification.hasLog(Level.DEBUG, "Completed check"), 
                "Should log case check completion");
        assertFalse(logVerification.hasLog(Level.INFO, "Hearing change detected"), 
                "Should NOT log change detection");
    }

    @Test
    void testCheckCaseForUpdates_MonitoringDisabled() throws PortalQueryException {
        // Given
        testCase.setMonitoringEnabled(false);
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));

        // When
        boolean changeDetected = caseMonitoringService.checkCaseForUpdates(1L);

        // Then
        assertFalse(changeDetected, "No change when monitoring disabled");
        verify(courtCaseRepository).findById(1L);
        verify(notificationSettingsRepository, never()).findByCourtCaseId(any());
        verify(portalQueryService, never()).fetchCaseDetails(anyString(), anyString());
        verify(notificationService, never()).sendHearingDateNotification(any(), any(), any(), any(), any());
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.DEBUG, "monitoring is disabled"), 
                "Should log that monitoring is disabled");
        assertFalse(logVerification.hasLog(Level.INFO, "Hearing change detected"), 
                "Should NOT log change detection when disabled");
    }

    @Test
    void testUpdateNotificationSettings() {
        // Given
        NotificationSettings newSettings = new NotificationSettings();
        newSettings.setNotificationIntervalMinutes(180);
        newSettings.setEmailEnabled(false);
        newSettings.setSmsEnabled(true);
        newSettings.setNotifyOnStatusChanges(false);
        newSettings.setNotifyOnHearingChanges(true);
        newSettings.setNotifyOnPartyChanges(false);
        newSettings.setNotifyOnProceduralStageChanges(true);

        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(notificationSettingsRepository.save(any(NotificationSettings.class))).thenReturn(testSettings);

        // When
        caseMonitoringService.updateNotificationSettings(1L, newSettings);

        // Then
        verify(notificationSettingsRepository).findByCourtCaseId(1L);
        verify(notificationSettingsRepository).save(testSettings);
        assertEquals(180, testSettings.getNotificationIntervalMinutes());
        assertFalse(testSettings.getEmailEnabled());
        assertTrue(testSettings.getSmsEnabled());
        assertFalse(testSettings.getNotifyOnStatusChanges());
        assertTrue(testSettings.getNotifyOnHearingChanges());
        assertFalse(testSettings.getNotifyOnPartyChanges());
        assertTrue(testSettings.getNotifyOnProceduralStageChanges());
    }

    @Test
    void testIsCaseBeingMonitored_True() {
        // Given
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));

        // When
        boolean isMonitored = caseMonitoringService.isCaseBeingMonitored(1L);

        // Then
        assertTrue(isMonitored);
        verify(notificationSettingsRepository).findByCourtCaseId(1L);
    }

    @Test
    void testIsCaseBeingMonitored_False() {
        // Given
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.empty());

        // When
        boolean isMonitored = caseMonitoringService.isCaseBeingMonitored(1L);

        // Then
        assertFalse(isMonitored);
        verify(notificationSettingsRepository).findByCourtCaseId(1L);
    }

    @Test
    void testScheduleNextCheck() {
        // Given
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(notificationSettingsRepository.save(any(NotificationSettings.class))).thenReturn(testSettings);

        // When
        caseMonitoringService.scheduleNextCheck(1L);

        // Then
        verify(notificationSettingsRepository).findByCourtCaseId(1L);
        verify(notificationSettingsRepository).save(testSettings);
        assertNotNull(testSettings.getNextCheckAt());
    }
}
