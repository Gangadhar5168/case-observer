package ro.signsofter.caseobserver.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.NotificationSettings;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.entity.UserCase;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import ro.signsofter.caseobserver.external.PortalQueryService;
import ro.signsofter.caseobserver.external.dto.caseResponse.CaseDetailsDto;
import ro.signsofter.caseobserver.repository.CourtCaseRepository;
import ro.signsofter.caseobserver.repository.NotificationSettingsRepository;
import ro.signsofter.caseobserver.repository.UserCaseRepository;
import ro.signsofter.caseobserver.entity.Hearing;
import ro.signsofter.caseobserver.external.dto.caseResponse.HearingDto;
import ro.signsofter.caseobserver.service.NotificationService;

import java.time.LocalDateTime;

import java.util.Collections;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Integration test to verify the complete monitoring workflow:
 * 1. Start monitoring a case
 * 2. Check for updates (with actual change detection)
 * 3. Verify notifications are sent when changes are detected
 */
@ExtendWith(MockitoExtension.class)
class MonitoringIntegrationTest {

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
    private CaseDetailsDto initialCaseData;
    private CaseDetailsDto updatedCaseData;

    @BeforeEach
    void setUp() {
        // Setup test case (initial state)
        testCase = new CourtCase();
        testCase.setId(1L);
        testCase.setCaseNumber("12345/2025");
        testCase.setCourtName("TRIBUNALUL_BUCURESTI");
        testCase.setStatus("Fond");
        testCase.setProceduralStage("Fond");
        testCase.setMonitoringEnabled(false);
        testCase.setHearings(new java.util.ArrayList<>());

        // Setup test user
        testUser = new User();
        testUser.setId(1L);
        testUser.setUsername("lawyer12");
        testUser.setEmail("lawyer1@example.com");

        // Setup test user case
        testUserCase = new UserCase();
        testUserCase.setUser(testUser);
        testUserCase.setCourtCase(testCase);

        // Initial case data from portal
        initialCaseData = new CaseDetailsDto();
        initialCaseData.setNumber("12345/2025");
        initialCaseData.setInstitution("TRIBUNALUL_BUCURESTI");
        initialCaseData.setProceduralStage("Fond");
        initialCaseData.setCaseCategory("Civil");
        initialCaseData.setSubject("Contract dispute");
        initialCaseData.setDepartment("Civil");
        initialCaseData.setHearings(Collections.emptyList());
        initialCaseData.setParties(Collections.emptyList());

        // Updated case data (with changes)
        updatedCaseData = new CaseDetailsDto();
        updatedCaseData.setNumber("12345/2025");
        updatedCaseData.setInstitution("TRIBUNALUL_BUCURESTI");
        updatedCaseData.setProceduralStage("Procedura"); // Changed
        updatedCaseData.setCaseCategory("Civil");
        updatedCaseData.setSubject("Contract dispute");
        updatedCaseData.setDepartment("Civil");
        updatedCaseData.setHearings(Collections.emptyList());
        updatedCaseData.setParties(Collections.emptyList());

        // Setup notification settings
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
    }

    @Test
    void testCompleteMonitoringWorkflow_DetectsHearingChangeAndSendsNotification() throws PortalQueryException {
        // STEP 1: Start monitoring the case
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.empty());
        
        caseMonitoringService.startMonitoringCase(1L, 60);
        
        // Verify monitoring was started
        verify(courtCaseRepository).findById(1L);
        verify(courtCaseRepository).save(argThat(CourtCase::getMonitoringEnabled));
        verify(notificationSettingsRepository).save(any(NotificationSettings.class));

        // STEP 2: Check for updates with new hearing detected
        // Case has no future hearings, portal has a new future hearing
        testCase.setHearings(new java.util.ArrayList<>());
        
        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1);
        HearingDto newHearing = new HearingDto();
        newHearing.setDate(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        newHearing.setTime(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        updatedCaseData.setHearings(Collections.singletonList(newHearing));
        
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Collections.singletonList(testUserCase));
        when(portalQueryService.fetchCaseDetails(testCase.getCaseNumber(), testCase.getCourtName()))
                .thenReturn(updatedCaseData);

        // STEP 3: Check for updates
        caseMonitoringService.checkCaseForUpdates(1L);

        // STEP 4: Verify notification was sent
        verify(courtCaseRepository, atLeastOnce()).findById(1L);
        verify(notificationSettingsRepository, atLeastOnce()).findByCourtCaseId(1L);
        verify(userCaseRepository).findByCourtCaseId(1L);
        verify(portalQueryService).fetchCaseDetails(anyString(), anyString());
        
        // Critical verification: hearing date notification was sent to the user
        verify(notificationService).sendHearingDateNotification(
            eq(testUser), 
            eq(testCase), 
            any(LocalDateTime.class), // new hearing date
            isNull(), // previous hearing date (null for new hearing)
            eq(testSettings)
        );
        
        // Verify settings were updated with next check time
        verify(notificationSettingsRepository, atLeastOnce()).save(any(NotificationSettings.class));
    }

    @Test
    void testMonitoringWorkflow_NoHearingChanges_NoNotification() throws PortalQueryException {
        // Start monitoring
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.empty());
        
        caseMonitoringService.startMonitoringCase(1L, 60);

        // Check for updates with no hearing changes
        // Case and portal have same future hearing
        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1);
        Hearing existingHearing = new Hearing();
        existingHearing.setHearingDate(tomorrow);
        testCase.setHearings(new java.util.ArrayList<>(Collections.singletonList(existingHearing)));
        
        HearingDto sameHearing = new HearingDto();
        sameHearing.setDate(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        sameHearing.setTime(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        initialCaseData.setHearings(Collections.singletonList(sameHearing));
        
        reset(notificationSettingsRepository);
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(initialCaseData);

        // Check for updates
        caseMonitoringService.checkCaseForUpdates(1L);

        // Verify NO notification was sent (no hearing change)
        verify(notificationService, never()).sendHearingDateNotification(any(), any(), any(), any(), any());
        
        // But settings were still updated for next check
        verify(notificationSettingsRepository).save(testSettings);
    }

    @Test
    void testMonitoringWorkflow_UserPreferenceFiltering() throws PortalQueryException {
        // Setup: enable monitoring and user disabled hearing change notifications
        testCase.setMonitoringEnabled(true);
        testCase.setHearings(new java.util.ArrayList<>());
        testSettings.setNotifyOnHearingChanges(false); // User disabled hearing notifications
        
        LocalDateTime tomorrow = LocalDateTime.now().plusDays(1);
        HearingDto newHearing = new HearingDto();
        newHearing.setDate(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        newHearing.setTime(tomorrow.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")));
        initialCaseData.setHearings(Collections.singletonList(newHearing));
        
        when(courtCaseRepository.findById(1L)).thenReturn(Optional.of(testCase));
        when(notificationSettingsRepository.findByCourtCaseId(1L)).thenReturn(Optional.of(testSettings));
        when(userCaseRepository.findByCourtCaseId(1L)).thenReturn(Collections.singletonList(testUserCase));
        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(initialCaseData);

        caseMonitoringService.checkCaseForUpdates(1L);

        // Since user disabled hearing notifications, NO notification should be sent
        verify(notificationService, never()).sendHearingDateNotification(any(), any(), any(), any(), any());
        // But the case was still checked and updated
        verify(courtCaseRepository).findById(1L);
        verify(notificationSettingsRepository).findByCourtCaseId(1L);
        verify(portalQueryService).fetchCaseDetails(anyString(), anyString());
        verify(courtCaseRepository).save(testCase); // Case should still be updated
    }
}
