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
import ro.signsofter.caseobserver.entity.Hearing;
import ro.signsofter.caseobserver.entity.NotificationSettings;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.entity.UserCase;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import ro.signsofter.caseobserver.external.PortalQueryService;
import ro.signsofter.caseobserver.external.dto.caseResponse.CaseDetailsDto;
import ro.signsofter.caseobserver.external.dto.caseResponse.HearingDto;
import ro.signsofter.caseobserver.repository.CourtCaseRepository;
import ro.signsofter.caseobserver.repository.NotificationSettingsRepository;
import ro.signsofter.caseobserver.repository.UserCaseRepository;
import ro.signsofter.caseobserver.service.NotificationService;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Integration tests for hearing date change detection and notification flow.
 * Tests the complete flow from monitoring check to notification delivery.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Hearing Date Change Detection Integration Tests")
class HearingDateChangeDetectionIntegrationTest {

    @Mock
    private CourtCaseRepository courtCaseRepository;

    @Mock
    private NotificationSettingsRepository notificationSettingsRepository;

    @Mock
    private UserCaseRepository userCaseRepository;

    @Mock
    private PortalQueryService portalQueryService;

    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private CaseMonitoringServiceImpl caseMonitoringService;

    private CourtCase testCase;
    private NotificationSettings testSettings;
    private User testUser;
    private UserCase testUserCase;
    private LocalDateTime now;
    private LocalDateTime tomorrow;
    private LocalDateTime nextWeek;
    private LogVerificationHelper logVerification;

    @BeforeEach
    void setUp() {
        // Setup log verification
        logVerification = new LogVerificationHelper(CaseMonitoringServiceImpl.class);
        MDC.put("correlationId", "test-correlation-id");
        now = LocalDateTime.now();
        tomorrow = now.plusDays(1);
        nextWeek = now.plusDays(7);

        testCase = new CourtCase();
        testCase.setId(1L);
        testCase.setCaseNumber("1234/2024");
        testCase.setCourtName("JudecatoriaCRAIOVA");
        testCase.setMonitoringEnabled(true);
        testCase.setHearings(new java.util.ArrayList<>());

        testUser = new User();
        testUser.setId(1L);
        testUser.setUsername("lawyer1");
        testUser.setEmail("lawyer1@example.com");

        testUserCase = new UserCase();
        testUserCase.setUser(testUser);
        testUserCase.setCourtCase(testCase);

        testSettings = new NotificationSettings();
        testSettings.setId(1L);
        testSettings.setCourtCase(testCase);
        testSettings.setNotificationIntervalMinutes(60);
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
    @DisplayName("Should detect and notify when new future hearing is added")
    void checkCaseForUpdates_NewFutureHearingAdded_SendsNotification() throws PortalQueryException {
        // Given: Case has no future hearings, portal has one
        testCase.setHearings(new java.util.ArrayList<>());

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto newHearing = createHearingDto(tomorrow);
        portalData.setHearings(Arrays.asList(newHearing));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        boolean changeDetected = caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should send notification about new hearing
        assertTrue(changeDetected, "Change should be detected");
        ArgumentCaptor<LocalDateTime> nextDateCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> previousDateCaptor = ArgumentCaptor.forClass(LocalDateTime.class);

        verify(notificationService).sendHearingDateNotification(
            eq(testUser),
            eq(testCase),
            nextDateCaptor.capture(),
            previousDateCaptor.capture(),
            eq(testSettings)
        );

        assertNotNull(nextDateCaptor.getValue(), "Next hearing date should not be null");
        assertNull(previousDateCaptor.getValue(), "Previous hearing date should be null for new hearing");
        verify(courtCaseRepository).save(testCase);
        
        // Verify logs
        assertTrue(logVerification.hasLog(Level.DEBUG, "Checking case"), 
                "Should log case check start");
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
    @DisplayName("Should detect and notify when hearing date changes")
    void checkCaseForUpdates_HearingDateChanged_SendsNotification() throws PortalQueryException {
        // Given: Case has hearing tomorrow, portal has hearing next week
        Hearing existingHearing = createHearing(tomorrow);
        testCase.setHearings(new java.util.ArrayList<>(Arrays.asList(existingHearing)));

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto changedHearing = createHearingDto(nextWeek);
        portalData.setHearings(Arrays.asList(changedHearing));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should send notification about changed hearing date
        verify(notificationService).sendHearingDateNotification(
            eq(testUser),
            eq(testCase),
            any(LocalDateTime.class),
            any(LocalDateTime.class),
            eq(testSettings)
        );
        verify(courtCaseRepository).save(testCase);
    }

    @Test
    @DisplayName("Should detect and notify when new hearing added alongside existing")
    void checkCaseForUpdates_NewHearingAddedAlongsideExisting_SendsNotification() throws PortalQueryException {
        // Given: Case has hearing tomorrow, portal has tomorrow + next week
        Hearing existingHearing = createHearing(tomorrow);
        // Use ArrayList to ensure it's modifiable
        testCase.setHearings(new java.util.ArrayList<>(Arrays.asList(existingHearing)));

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto existingHearingDto = createHearingDto(tomorrow);
        HearingDto newHearingDto = createHearingDto(nextWeek);
        portalData.setHearings(Arrays.asList(existingHearingDto, newHearingDto));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should detect new hearing and send notification
        verify(notificationService).sendHearingDateNotification(
            eq(testUser),
            eq(testCase),
            any(LocalDateTime.class),
            any(LocalDateTime.class),
            eq(testSettings)
        );
    }

    @Test
    @DisplayName("Should detect and notify when hearing is cancelled")
    void checkCaseForUpdates_HearingCancelled_SendsNotification() throws PortalQueryException {
        // Given: Case has hearing tomorrow, portal has no future hearings
        Hearing existingHearing = createHearing(tomorrow);
        testCase.setHearings(new java.util.ArrayList<>(Arrays.asList(existingHearing)));

        CaseDetailsDto portalData = createCaseDetailsDto();
        portalData.setHearings(Collections.emptyList()); // No future hearings

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should send notification about cancelled hearing
        ArgumentCaptor<LocalDateTime> nextDateCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(notificationService).sendHearingDateNotification(
            eq(testUser),
            eq(testCase),
            nextDateCaptor.capture(),
            any(LocalDateTime.class),
            eq(testSettings)
        );

        assertNull(nextDateCaptor.getValue(), "Next hearing date should be null when cancelled");
    }

    @Test
    @DisplayName("Should not notify when no hearing changes detected")
    void checkCaseForUpdates_NoHearingChanges_DoesNotNotify() throws PortalQueryException {
        // Given: Case and portal have same future hearing
        Hearing existingHearing = createHearing(tomorrow);
        testCase.setHearings(new java.util.ArrayList<>(Arrays.asList(existingHearing)));

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto sameHearing = createHearingDto(tomorrow);
        portalData.setHearings(Arrays.asList(sameHearing));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should NOT send notification
        verify(notificationService, never()).sendHearingDateNotification(
            any(), any(), any(), any(), any()
        );
        // But should still update basic fields
        verify(courtCaseRepository).save(testCase);
    }

    @Test
    @DisplayName("Should ignore past hearings when detecting changes")
    void checkCaseForUpdates_PastHearingsIgnored_OnlyFutureConsidered() throws PortalQueryException {
        // Given: Case has past hearing, portal has future hearing
        Hearing pastHearing = createHearing(now.minusDays(1));
        testCase.setHearings(new java.util.ArrayList<>(Arrays.asList(pastHearing)));

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto futureHearing = createHearingDto(tomorrow);
        portalData.setHearings(Arrays.asList(futureHearing));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should detect new future hearing (past one ignored)
        verify(notificationService).sendHearingDateNotification(
            eq(testUser),
            eq(testCase),
            any(LocalDateTime.class),
            isNull(), // No previous future hearing
            eq(testSettings)
        );
    }

    @Test
    @DisplayName("Should respect user notification preferences")
    void checkCaseForUpdates_HearingNotificationsDisabled_DoesNotNotify() throws PortalQueryException {
        // Given: Hearing notifications disabled
        testSettings.setNotifyOnHearingChanges(false);

        Hearing existingHearing = createHearing(tomorrow);
        testCase.setHearings(new java.util.ArrayList<>(Arrays.asList(existingHearing)));

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto changedHearing = createHearingDto(nextWeek);
        portalData.setHearings(Arrays.asList(changedHearing));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should NOT send notification (user disabled it)
        verify(notificationService, never()).sendHearingDateNotification(
            any(), any(), any(), any(), any()
        );
    }

    @Test
    @DisplayName("Should notify all users monitoring the case")
    void checkCaseForUpdates_MultipleUsersMonitoring_NotifiesAll() throws PortalQueryException {
        // Given: Multiple users monitoring the case
        User user2 = new User();
        user2.setId(2L);
        user2.setEmail("lawyer2@example.com");

        UserCase userCase2 = new UserCase();
        userCase2.setUser(user2);
        userCase2.setCourtCase(testCase);

        testCase.setHearings(new java.util.ArrayList<>());

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto newHearing = createHearingDto(tomorrow);
        portalData.setHearings(Arrays.asList(newHearing));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase, userCase2));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should notify both users
        verify(notificationService, times(2)).sendHearingDateNotification(
            any(User.class),
            eq(testCase),
            any(LocalDateTime.class),
            any(),
            eq(testSettings)
        );
    }

    @Test
    @DisplayName("Should update case hearings when change detected")
    void checkCaseForUpdates_HearingChange_UpdatesCaseHearings() throws PortalQueryException {
        // Given
        testCase.setHearings(new java.util.ArrayList<>());

        CaseDetailsDto portalData = createCaseDetailsDto();
        HearingDto newHearing = createHearingDto(tomorrow);
        newHearing.setJudicialPanel("Panel 1");
        newHearing.setSolution("Scheduled");
        portalData.setHearings(Arrays.asList(newHearing));

        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Arrays.asList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(portalData);

        // When
        caseMonitoringService.checkCaseForUpdates(1L);

        // Then: Should update case with new hearings
        ArgumentCaptor<CourtCase> caseCaptor = ArgumentCaptor.forClass(CourtCase.class);
        verify(courtCaseRepository).save(caseCaptor.capture());
        
        CourtCase savedCase = caseCaptor.getValue();
        assertNotNull(savedCase.getHearings());
        assertEquals(1, savedCase.getHearings().size());
        assertEquals("Panel 1", savedCase.getHearings().get(0).getJudicialPanel());
    }

    // ========== Helper Methods ==========

    private Hearing createHearing(LocalDateTime date) {
        Hearing hearing = new Hearing();
        hearing.setId(1L);
        hearing.setHearingDate(date);
        hearing.setPronouncementDate(date);
        hearing.setJudicialPanel("Panel 1");
        hearing.setSolution("Scheduled");
        hearing.setDescription("Test hearing");
        hearing.setCourtCase(testCase);
        return hearing;
    }

    private HearingDto createHearingDto(LocalDateTime date) {
        HearingDto dto = new HearingDto();
        dto.setDate(date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        dto.setTime(date.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        dto.setJudicialPanel("Panel 1");
        dto.setSolution("Scheduled");
        dto.setSummary("Test hearing");
        return dto;
    }

    private CaseDetailsDto createCaseDetailsDto() {
        CaseDetailsDto dto = new CaseDetailsDto();
        dto.setNumber("1234/2024");
        dto.setInstitution("JudecatoriaCRAIOVA");
        dto.setProceduralStage("Fond");
        dto.setCaseCategory("Civil");
        dto.setSubject("Test case");
        dto.setDepartment("Civil");
        return dto;
    }
}

