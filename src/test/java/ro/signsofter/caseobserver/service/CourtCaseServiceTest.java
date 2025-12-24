package ro.signsofter.caseobserver.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ro.signsofter.caseobserver.controller.dto.CreateCaseRequestDto;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.Hearing;
import ro.signsofter.caseobserver.entity.Party;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.entity.UserCase;
import ro.signsofter.caseobserver.exception.CaseAlreadyExistsException;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import ro.signsofter.caseobserver.external.PortalQueryService;
import ro.signsofter.caseobserver.external.dto.caseResponse.CaseDetailsDto;
import ro.signsofter.caseobserver.external.dto.caseResponse.HearingDto;
import ro.signsofter.caseobserver.external.dto.caseResponse.PartyDto;
import ro.signsofter.caseobserver.repository.CourtCaseRepository;
import ro.signsofter.caseobserver.repository.UserCaseRepository;
import ro.signsofter.caseobserver.repository.UserRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourtCaseServiceTest {

    @Mock private CourtCaseRepository courtCaseRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserCaseRepository userCaseRepository;
    @Mock private ro.signsofter.caseobserver.repository.NotificationSettingsRepository notificationSettingsRepository;
    @Mock private PortalQueryService portalQueryService;
    @Mock private ro.signsofter.caseobserver.service.CaseMonitoringService caseMonitoringService;

    @InjectMocks private CourtCaseService courtCaseService;

    @Test
    void createCase_mapsExternalDataAndSaves() throws PortalQueryException {
        // Arrange external response
        // Case doesn't exist yet
        when(courtCaseRepository.findByCaseNumber(anyString())).thenReturn(Optional.empty());
        HearingDto hearingDto = new HearingDto();
        hearingDto.setDate("2025-09-01");
        hearingDto.setTime("10:30");
        hearingDto.setSolution("Amana");
        hearingDto.setSummary("Short summary");
        hearingDto.setJudicialPanel("Panel 1");

        PartyDto partyDto = new PartyDto();
        partyDto.setName("John Doe");
        partyDto.setRole("Reclamant");

        CaseDetailsDto details = new CaseDetailsDto();
        details.setNumber("12345/2025");
        details.setInstitution("TRIBUNALUL BUCURESTI");
        details.setProceduralStage("Fond");
        details.setCaseCategory("Civil");
        details.setDepartment("Civil");
        details.setSubject("Litigiu");
        details.setHearings(List.of(hearingDto));
        details.setParties(List.of(partyDto));

        when(portalQueryService.fetchCaseDetails(anyString(), anyString())).thenReturn(details);
        when(courtCaseRepository.save(any(CourtCase.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateCaseRequestDto request = new CreateCaseRequestDto();
        request.setCaseNumber("12345/2025");
        request.setInstitution("TRIBUNALUL BUCURESTI");
        request.setCaseName("Popescu vs Ionescu");

        // Act
        CourtCase saved = courtCaseService.createCase(request);

        // Assert mapping
        assertThat(saved.getCaseNumber()).isEqualTo("12345/2025");
        assertThat(saved.getImposedName()).isEqualTo("Popescu vs Ionescu");
        assertThat(saved.getCourtName()).isEqualTo("TRIBUNALUL BUCURESTI");
        assertThat(saved.getProceduralStage()).isEqualTo("Fond");
        assertThat(saved.getCategory()).isEqualTo("Civil");
        assertThat(saved.getDepartment()).isEqualTo("Civil");
        assertThat(saved.getSubject()).isEqualTo("Litigiu");

        assertThat(saved.getHearings()).hasSize(1);
        Hearing h = saved.getHearings().get(0);
        assertThat(h.getJudicialPanel()).isEqualTo("Panel 1");
        assertThat(h.getSolution()).isEqualTo("Amana");
        assertThat(h.getDescription()).isEqualTo("Short summary");
        assertThat(h.getHearingDate()).isNotNull();
        assertThat(h.getPronouncementDate()).isNotNull();

        assertThat(saved.getParties()).hasSize(1);
        Party p = saved.getParties().get(0);
        assertThat(p.getName()).isEqualTo("John Doe");
        assertThat(p.getRole()).isEqualTo("Reclamant");

        // Verify save invoked
        ArgumentCaptor<CourtCase> captor = ArgumentCaptor.forClass(CourtCase.class);
        verify(courtCaseRepository).save(captor.capture());
        assertThat(captor.getValue().getCaseNumber()).isEqualTo("12345/2025");
    }

    @Test
    void getCasesForUser_returnsUserCases() {
        // Arrange
        String username = "testuser";
        
        CourtCase case1 = new CourtCase();
        case1.setId(1L);
        case1.setCaseNumber("12345/2025");
        case1.setCourtName("TRIBUNALUL BUCURESTI");
        
        CourtCase case2 = new CourtCase();
        case2.setId(2L);
        case2.setCaseNumber("67890/2025");
        case2.setCourtName("TRIBUNALUL CLUJ");
        
        UserCase userCase1 = new UserCase();
        userCase1.setCourtCase(case1);
        
        UserCase userCase2 = new UserCase();
        userCase2.setCourtCase(case2);
        
        List<UserCase> userCases = List.of(userCase1, userCase2);
        
        when(userCaseRepository.findByUserUsername(username)).thenReturn(userCases);
        
        // Act
        List<CourtCase> result = courtCaseService.getCasesForUser(username);
        
        // Assert
        assertThat(result).hasSize(2);
        assertThat(result.get(0).getCaseNumber()).isEqualTo("12345/2025");
        assertThat(result.get(1).getCaseNumber()).isEqualTo("67890/2025");
        
        verify(userCaseRepository).findByUserUsername(username);
    }

    @Test
    void getCasesForUser_returnsEmptyList_whenUserHasNoCases() {
        // Arrange
        String username = "testuser";
        when(userCaseRepository.findByUserUsername(username)).thenReturn(List.of());
        
        // Act
        List<CourtCase> result = courtCaseService.getCasesForUser(username);
        
        // Assert
        assertThat(result).isEmpty();
        verify(userCaseRepository).findByUserUsername(username);
    }

    @Test
    void createCase_returnsExistingCase_whenCaseNumberAlreadyExists() throws PortalQueryException {
        // Scenario: Case already exists in database, should return it without fetching from portal
        CreateCaseRequestDto request = new CreateCaseRequestDto();
        request.setCaseNumber("9804/215/2021");
        request.setInstitution("TRIBUNALUL BUCURESTI");

        CourtCase existingCase = new CourtCase();
        existingCase.setId(1L);
        existingCase.setCaseNumber("9804/215/2021");
        existingCase.setCourtName("TRIBUNALUL BUCURESTI");
        existingCase.setStatus("Fond");

        // Case exists in repository
        when(courtCaseRepository.findByCaseNumber("9804/215/2021")).thenReturn(Optional.of(existingCase));

        // Act
        CourtCase result = courtCaseService.createCase(request);

        // Assert - should return existing case without fetching from portal
        assertThat(result).isSameAs(existingCase);
        assertThat(result.getCaseNumber()).isEqualTo("9804/215/2021");
        
        // Verify portal was NOT called (case already exists)
        verify(portalQueryService, never()).fetchCaseDetails(anyString(), anyString());
        verify(courtCaseRepository, never()).save(any(CourtCase.class));
    }

    @Test
    void saveUserCase_throwsException_whenUserAlreadyHasCase() {
        // Scenario: User tries to link a case they already have
        String username = "testuser";
        CourtCase courtCase = new CourtCase();
        courtCase.setId(1L);
        courtCase.setCaseNumber("9804/215/2021");

        UserCase existingUserCase = new UserCase();
        when(userCaseRepository.findByUserUsernameAndCaseId(username, 1L))
                .thenReturn(Optional.of(existingUserCase));

        // Act & Assert
        assertThatThrownBy(() -> courtCaseService.saveUserCase(username, courtCase))
                .isInstanceOf(CaseAlreadyExistsException.class)
                .hasMessageContaining("Case 9804/215/2021 already exists in your list");

        // Verify user repository was not called (early exit)
        verify(userRepository, never()).findByUsername(anyString());
        verify(userCaseRepository, never()).save(any(UserCase.class));
    }

    @Test
    void saveUserCase_linksCaseToUser_whenUserDoesNotHaveIt() {
        // Scenario: User doesn't have the case, should link it
        String username = "testuser";
        CourtCase courtCase = new CourtCase();
        courtCase.setId(1L);
        courtCase.setCaseNumber("9804/215/2021");

        User user = new User();
        user.setId(1L);
        user.setUsername(username);

        // User doesn't have this case
        when(userCaseRepository.findByUserUsernameAndCaseId(username, 1L))
                .thenReturn(Optional.empty());
        when(userRepository.findByUsername(username)).thenReturn(Optional.of(user));
        when(userCaseRepository.save(any(UserCase.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act
        courtCaseService.saveUserCase(username, courtCase);

        // Assert
        verify(userRepository).findByUsername(username);
        verify(userCaseRepository).save(argThat(uc -> 
            uc.getUser().equals(user) && uc.getCourtCase().equals(courtCase)
        ));
    }

    @Test
    void saveUserCase_allowsMultipleUsersToLinkSameCase_withoutConflicts() {
        // Scenario: Two users can link the same case without conflicts
        // This ensures the many-to-many relationship works correctly
        
        // Shared case that both users will link
        CourtCase sharedCase = new CourtCase();
        sharedCase.setId(1L);
        sharedCase.setCaseNumber("9804/215/2021");
        sharedCase.setCourtName("TRIBUNALUL BUCURESTI");

        // User 1
        User user1 = new User();
        user1.setId(1L);
        user1.setUsername("user1");
        
        // User 2
        User user2 = new User();
        user2.setId(2L);
        user2.setUsername("user2");

        // User1 doesn't have this case yet
        when(userCaseRepository.findByUserUsernameAndCaseId("user1", 1L))
                .thenReturn(Optional.empty());
        when(userRepository.findByUsername("user1")).thenReturn(Optional.of(user1));
        
        // User2 doesn't have this case yet
        when(userCaseRepository.findByUserUsernameAndCaseId("user2", 1L))
                .thenReturn(Optional.empty());
        when(userRepository.findByUsername("user2")).thenReturn(Optional.of(user2));
        
        // Mock save to return the saved UserCase
        when(userCaseRepository.save(any(UserCase.class))).thenAnswer(inv -> inv.getArgument(0));

        // Act: User1 links the case
        courtCaseService.saveUserCase("user1", sharedCase);
        
        // Act: User2 links the same case
        courtCaseService.saveUserCase("user2", sharedCase);

        // Assert: Both users successfully linked the case
        ArgumentCaptor<UserCase> captor = ArgumentCaptor.forClass(UserCase.class);
        
        // Verify total saves: 2 (one per user) and capture all saved entities
        verify(userCaseRepository, times(2)).save(captor.capture());
        
        // Get all saved UserCase entities (captured during verification)
        List<UserCase> savedUserCases = captor.getAllValues();
        
        // Verify we have exactly 2 UserCase entries
        assertThat(savedUserCases).hasSize(2);
        
        // Verify User1's link was saved
        UserCase user1Link = savedUserCases.stream()
                .filter(uc -> uc.getUser().getId().equals(1L))
                .findFirst()
                .orElseThrow(() -> new AssertionError("User1's link not found"));
        assertThat(user1Link.getCourtCase()).isEqualTo(sharedCase);
        assertThat(user1Link.getUser().getId()).isEqualTo(1L);
        assertThat(user1Link.getUser().getUsername()).isEqualTo("user1");
        
        // Verify User2's link was saved
        UserCase user2Link = savedUserCases.stream()
                .filter(uc -> uc.getUser().getId().equals(2L))
                .findFirst()
                .orElseThrow(() -> new AssertionError("User2's link not found"));
        assertThat(user2Link.getCourtCase()).isEqualTo(sharedCase);
        assertThat(user2Link.getUser().getId()).isEqualTo(2L);
        assertThat(user2Link.getUser().getUsername()).isEqualTo("user2");
        
        // Verify both links point to the same case (shared case)
        assertThat(user1Link.getCourtCase().getId()).isEqualTo(sharedCase.getId());
        assertThat(user2Link.getCourtCase().getId()).isEqualTo(sharedCase.getId());
        assertThat(user1Link.getCourtCase().getId()).isEqualTo(user2Link.getCourtCase().getId());
        
        // Verify both users were looked up
        verify(userRepository).findByUsername("user1");
        verify(userRepository).findByUsername("user2");
        
        // Verify both checks for existing UserCase were performed
        verify(userCaseRepository).findByUserUsernameAndCaseId("user1", 1L);
        verify(userCaseRepository).findByUserUsernameAndCaseId("user2", 1L);
        
        // Key assertion: No exceptions thrown, both operations succeeded
        // This proves the many-to-many relationship allows multiple users to share the same case
    }

    @Test
    void removeCaseFromUser_deletesOnlyUserCaseLink_caseRemainsForOtherUsers() {
        // Scenario: User1 removes case from their list, but User2 still has it
        // This ensures the case itself is not deleted, only the UserCase link
        
        String username1 = "user1";
        Long caseId = 1L;
        
        CourtCase sharedCase = new CourtCase();
        sharedCase.setId(caseId);
        sharedCase.setCaseNumber("9804/215/2021");
        
        UserCase user1Link = new UserCase();
        user1Link.setUser(new User());
        user1Link.getUser().setId(1L);
        user1Link.getUser().setUsername(username1);
        user1Link.setCourtCase(sharedCase);
        
        // User1 has the case
        when(userCaseRepository.findByUserUsernameAndCaseId(username1, caseId))
                .thenReturn(Optional.of(user1Link));
        
        // Act: User1 removes case from their list
        courtCaseService.removeCaseFromUser(username1, caseId);
        
        // Assert: Only User1's link was deleted
        verify(userCaseRepository).findByUserUsernameAndCaseId(username1, caseId);
        verify(userCaseRepository).delete(user1Link);
        
        // Verify case repository was NOT called (case itself is not deleted)
        verify(courtCaseRepository, never()).delete(any(CourtCase.class));
        verify(courtCaseRepository, never()).deleteById(anyLong());
        
        // Key assertion: Only the UserCase link is deleted, not the case itself
        // This means User2's link (if it exists) remains intact
    }

    @Test
    void removeCaseFromUser_whenMultipleUsersHaveSameCase_onlyRemovesOneUserLink() {
        // Full scenario: User1 and User2 both have the same case
        // User1 removes it → only User1's link is deleted
        // Case remains, User2's link remains intact
        
        String username1 = "user1";
        String username2 = "user2";
        Long caseId = 1L;
        
        CourtCase sharedCase = new CourtCase();
        sharedCase.setId(caseId);
        sharedCase.setCaseNumber("9804/215/2021");
        sharedCase.setCourtName("TRIBUNALUL BUCURESTI");
        
        User user1 = new User();
        user1.setId(1L);
        user1.setUsername(username1);
        
        User user2 = new User();
        user2.setId(2L);
        user2.setUsername(username2);
        
        UserCase user1Link = new UserCase();
        user1Link.setUser(user1);
        user1Link.setCourtCase(sharedCase);
        
        UserCase user2Link = new UserCase();
        user2Link.setUser(user2);
        user2Link.setCourtCase(sharedCase);
        
        // User1 has the case (we only need to stub for user1 since we're only removing user1's link)
        when(userCaseRepository.findByUserUsernameAndCaseId(username1, caseId))
                .thenReturn(Optional.of(user1Link));
        
        // Act: User1 removes case from their list
        courtCaseService.removeCaseFromUser(username1, caseId);
        
        // Assert: Only User1's link was deleted
        verify(userCaseRepository).findByUserUsernameAndCaseId(username1, caseId);
        verify(userCaseRepository).delete(user1Link);
        
        // Verify User2's link was NOT touched
        verify(userCaseRepository, never()).delete(user2Link);
        
        // Verify case itself was NOT deleted
        verify(courtCaseRepository, never()).delete(any(CourtCase.class));
        verify(courtCaseRepository, never()).deleteById(anyLong());
        
        // Key assertions:
        // 1. Only User1's UserCase link is deleted
        // 2. Case itself remains in database
        // 3. User2's link remains intact (User2 can still access the case)
        // 4. User2 can still see the case in their list
    }

    @Test
    void removeCaseFromUser_throwsException_whenUserDoesNotHaveCase() {
        // Scenario: User tries to remove a case they don't have
        String username = "user1";
        Long caseId = 999L;
        
        // User doesn't have this case
        when(userCaseRepository.findByUserUsernameAndCaseId(username, caseId))
                .thenReturn(Optional.empty());
        
        // Act & Assert
        assertThatThrownBy(() -> courtCaseService.removeCaseFromUser(username, caseId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Case not found in user's list");
        
        // Verify delete was never called
        verify(userCaseRepository, never()).delete(any(UserCase.class));
    }
}


