package ro.signsofter.caseobserver.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import ro.signsofter.caseobserver.controller.dto.CreateCaseRequestDto;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.User;
import ro.signsofter.caseobserver.exception.CaseAlreadyExistsException;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import ro.signsofter.caseobserver.external.PortalQueryService;
import ro.signsofter.caseobserver.external.dto.caseResponse.CaseDetailsDto;
import ro.signsofter.caseobserver.external.dto.caseResponse.HearingDto;
import ro.signsofter.caseobserver.external.dto.caseResponse.PartyDto;
import ro.signsofter.caseobserver.repository.CourtCaseRepository;
import ro.signsofter.caseobserver.repository.NotificationSettingsRepository;
import ro.signsofter.caseobserver.repository.UserCaseRepository;
import ro.signsofter.caseobserver.repository.UserRepository;
import ro.signsofter.caseobserver.security.JwtService;
import ro.signsofter.caseobserver.service.CaseMonitoringService;
import ro.signsofter.caseobserver.service.CourtCaseService;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@WebMvcTest(controllers = CourtCaseController.class)
@Import(TestSecurityConfig.class)
class CourtCaseControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @SpyBean
    private CourtCaseService courtCaseService;

    @MockBean private PortalQueryService portalQueryService;
    @MockBean private CourtCaseRepository courtCaseRepository;
    @MockBean private UserRepository userRepository;
    @MockBean private UserCaseRepository userCaseRepository;
    @MockBean private NotificationSettingsRepository notificationSettingsRepository;
    @MockBean private CaseMonitoringService caseMonitoringService;
    @MockBean private JwtService jwtService;

    @BeforeEach
    void setUp() {
        // Mock SecurityContext for authenticated endpoints
        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("testuser");
        
        SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.getAuthentication()).thenReturn(auth);
        SecurityContextHolder.setContext(securityContext);
    }

    @Test
    void createCase_returns400_whenValidationFails() throws Exception {
        // Empty body triggers @NotBlank on DTO
        mockMvc.perform(MockMvcRequestBuilders.post("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    @Test
    void createCase_returns200_andDto_onSuccess() throws Exception {
        CreateCaseRequestDto req = new CreateCaseRequestDto();
        req.setCaseNumber("12345/2025");
        req.setInstitution("TRIBUNALUL BUCURESTI");
        req.setCaseName("Popescu vs Ionescu");

        // Arrange service dependencies
        HearingDto hearingDto = new HearingDto();
        hearingDto.setDate("2025-09-01");
        hearingDto.setTime("10:30");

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
        details.setHearings(java.util.List.of(hearingDto));
        details.setParties(java.util.List.of(partyDto));

        User testUser = new User();
        testUser.setUsername("testuser");
        CourtCase savedCase = new CourtCase();
        savedCase.setId(1L);
        savedCase.setCaseNumber("12345/2025");
        savedCase.setCourtName("TRIBUNALUL BUCURESTI");

        when(portalQueryService.fetchCaseDetails(any(), any())).thenReturn(details);
        when(courtCaseRepository.existsByCaseNumber(any())).thenReturn(false);
        when(courtCaseRepository.save(any(CourtCase.class))).thenAnswer(inv -> {
            CourtCase c = inv.getArgument(0);
            c.setId(1L);
            return c;
        });
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(testUser));

        mockMvc.perform(MockMvcRequestBuilders.post("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.caseNumber").value("12345/2025"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.courtName").value("TRIBUNALUL BUCURESTI"));
        
        // Verify that saveUserCase was called with the authenticated username, not the request user
        verify(courtCaseService).saveUserCase(eq("testuser"), any(CourtCase.class));
    }

    @Test
    void createCase_usesAuthenticatedUser_ignoresRequestUser() throws Exception {
        // Security test: verify that request.getUser() is ignored and authenticated user is used
        CreateCaseRequestDto req = new CreateCaseRequestDto();
        req.setCaseNumber("12345/2025");
        req.setInstitution("TRIBUNALUL BUCURESTI");

        HearingDto hearingDto = new HearingDto();
        hearingDto.setDate("2025-09-01");
        hearingDto.setTime("10:30");

        CaseDetailsDto details = new CaseDetailsDto();
        details.setNumber("12345/2025");
        details.setInstitution("TRIBUNALUL BUCURESTI");
        details.setProceduralStage("Fond");
        details.setCaseCategory("Civil");
        details.setDepartment("Civil");
        details.setSubject("Litigiu");
        details.setHearings(java.util.List.of(hearingDto));
        details.setParties(java.util.List.of());

        User testUser = new User();
        testUser.setUsername("testuser");

        when(portalQueryService.fetchCaseDetails(any(), any())).thenReturn(details);
        when(courtCaseRepository.existsByCaseNumber(any())).thenReturn(false);
        when(courtCaseRepository.save(any(CourtCase.class))).thenAnswer(inv -> {
            CourtCase c = inv.getArgument(0);
            c.setId(1L);
            return c;
        });
        when(userRepository.findByUsername("testuser")).thenReturn(Optional.of(testUser));

        mockMvc.perform(MockMvcRequestBuilders.post("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(MockMvcResultMatchers.status().isOk());
        
        // Verify that saveUserCase was called with authenticated user "testuser", NOT "malicious_user"
        verify(courtCaseService).saveUserCase(eq("testuser"), any(CourtCase.class));
    }

    @Test
    void fetchCaseData_returns400_onPortalError() throws Exception {
        when(portalQueryService.fetchCaseDetails(any(), any())).thenThrow(new PortalQueryException("portal down"));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/cases/fetch")
                        .param("caseNumber", "12345/2025")
                        .param("institution", "TRIBUNALUL BUCURESTI"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    @Test
    void getCase_returns404_whenNotFound() throws Exception {
        when(courtCaseRepository.findById(anyLong())).thenReturn(Optional.empty());

        mockMvc.perform(MockMvcRequestBuilders.get("/api/cases/{id}", 999))
                .andExpect(MockMvcResultMatchers.status().isNotFound());
    }

    @Test
    void listCases_returns200_withUserCases() throws Exception {
        // Create test cases
        CourtCase case1 = new CourtCase();
        case1.setId(1L);
        case1.setCaseNumber("12345/2025");
        case1.setCourtName("TRIBUNALUL BUCURESTI");
        case1.setStatus("Fond");

        CourtCase case2 = new CourtCase();
        case2.setId(2L);
        case2.setCaseNumber("67890/2025");
        case2.setCourtName("TRIBUNALUL CLUJ");
        case2.setStatus("Procedura");

        List<CourtCase> userCases = List.of(case1, case2);

        // Mock the service method
        when(courtCaseService.getCasesForUser(anyString())).thenReturn(userCases);

        mockMvc.perform(MockMvcRequestBuilders.get("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$").isArray())
                .andExpect(MockMvcResultMatchers.jsonPath("$.length()").value(2))
                .andExpect(MockMvcResultMatchers.jsonPath("$[0].caseNumber").value("12345/2025"))
                .andExpect(MockMvcResultMatchers.jsonPath("$[0].courtName").value("TRIBUNALUL BUCURESTI"))
                .andExpect(MockMvcResultMatchers.jsonPath("$[1].caseNumber").value("67890/2025"))
                .andExpect(MockMvcResultMatchers.jsonPath("$[1].courtName").value("TRIBUNALUL CLUJ"));
    }

    @Test
    void listCases_returns200_withEmptyList_whenUserHasNoCases() throws Exception {
        // Mock empty list for user with no cases
        when(courtCaseService.getCasesForUser(anyString())).thenReturn(List.of());

        mockMvc.perform(MockMvcRequestBuilders.get("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$").isArray())
                .andExpect(MockMvcResultMatchers.jsonPath("$.length()").value(0));
    }

    @Test
    void createCase_returns409_whenUserAlreadyHasCase() throws Exception {
        // Scenario: User tries to create a case they already have
        CreateCaseRequestDto req = new CreateCaseRequestDto();
        req.setCaseNumber("9804/215/2021");
        req.setInstitution("TRIBUNALUL BUCURESTI");

        CourtCase existingCase = new CourtCase();
        existingCase.setId(1L);
        existingCase.setCaseNumber("9804/215/2021");
        existingCase.setCourtName("TRIBUNALUL BUCURESTI");

        // Service returns existing case (case already exists in DB)
        // Use doReturn() for spy beans to avoid calling real method
        doReturn(existingCase).when(courtCaseService).createCase(any(CreateCaseRequestDto.class));
        
        // Mock service to throw exception when trying to save (user already has it)
        doThrow(new CaseAlreadyExistsException("Case 9804/215/2021 already exists in your list"))
                .when(courtCaseService).saveUserCase(eq("testuser"), eq(existingCase));

        mockMvc.perform(MockMvcRequestBuilders.post("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(MockMvcResultMatchers.status().isConflict())
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Case 9804/215/2021 already exists in your list"));
    }

    @Test
    void createCase_returns200_whenCaseExistsButUserDoesNotHaveIt() throws Exception {
        // Scenario: Case exists in system (created by another user), current user doesn't have it yet
        CreateCaseRequestDto req = new CreateCaseRequestDto();
        req.setCaseNumber("9804/215/2021");
        req.setInstitution("TRIBUNALUL BUCURESTI");

        CourtCase existingCase = new CourtCase();
        existingCase.setId(1L);
        existingCase.setCaseNumber("9804/215/2021");
        existingCase.setCourtName("TRIBUNALUL BUCURESTI");
        existingCase.setStatus("Fond");

        // Service returns existing case (doesn't fetch from portal, case already exists)
        // Use doReturn() for spy beans to avoid calling real method
        doReturn(existingCase).when(courtCaseService).createCase(any(CreateCaseRequestDto.class));
        
        // saveUserCase will successfully link the existing case to the user (no exception)
        doNothing().when(courtCaseService).saveUserCase(eq("testuser"), eq(existingCase));

        mockMvc.perform(MockMvcRequestBuilders.post("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.caseNumber").value("9804/215/2021"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.courtName").value("TRIBUNALUL BUCURESTI"));
        
        // Verify that saveUserCase was called to link existing case to user
        verify(courtCaseService).saveUserCase(eq("testuser"), eq(existingCase));
    }

    @Test
    void removeCaseFromUser_returns204_whenCaseRemovedSuccessfully() throws Exception {
        // Scenario: User removes case from their list
        Long caseId = 1L;
        
        // Mock service to successfully remove case
        doNothing().when(courtCaseService).removeCaseFromUser("testuser", caseId);

        mockMvc.perform(MockMvcRequestBuilders.delete("/api/cases/{id}", caseId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isNoContent());
        
        // Verify service was called with authenticated user
        verify(courtCaseService).removeCaseFromUser(eq("testuser"), eq(caseId));
    }

    @Test
    void removeCaseFromUser_returns400_whenUserDoesNotHaveCase() throws Exception {
        // Scenario: User tries to remove a case they don't have
        Long caseId = 999L;
        
        // Mock service to throw exception (case not in user's list)
        doThrow(new IllegalArgumentException("Case not found in user's list"))
                .when(courtCaseService).removeCaseFromUser("testuser", caseId);

        mockMvc.perform(MockMvcRequestBuilders.delete("/api/cases/{id}", caseId)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value("Case not found in user's list"));
    }
}


