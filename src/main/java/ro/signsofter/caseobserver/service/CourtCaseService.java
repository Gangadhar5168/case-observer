package ro.signsofter.caseobserver.service;

import org.springframework.stereotype.Service;
import ro.signsofter.caseobserver.controller.dto.CreateCaseRequestDto;
import ro.signsofter.caseobserver.entity.*;
import ro.signsofter.caseobserver.exception.CaseAlreadyExistsException;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import ro.signsofter.caseobserver.external.PortalQueryService;
import ro.signsofter.caseobserver.external.dto.caseResponse.CaseDetailsDto;
import ro.signsofter.caseobserver.repository.CourtCaseRepository;
import ro.signsofter.caseobserver.repository.NotificationSettingsRepository;
import ro.signsofter.caseobserver.repository.UserCaseRepository;
import ro.signsofter.caseobserver.repository.UserRepository;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class CourtCaseService {

    private final CourtCaseRepository courtCaseRepository;
    private final UserRepository userRepository;
    private final UserCaseRepository userCaseRepository;
    private final NotificationSettingsRepository notificationSettingsRepository;
    private final PortalQueryService portalQueryService;
    private final CaseMonitoringService caseMonitoringService;

    public CourtCaseService(CourtCaseRepository courtCaseRepository,
                           UserRepository userRepository,
                           UserCaseRepository userCaseRepository,
                           NotificationSettingsRepository notificationSettingsRepository,
                           PortalQueryService portalQueryService,
                           CaseMonitoringService caseMonitoringService) {
        this.courtCaseRepository = courtCaseRepository;
        this.userRepository = userRepository;
        this.userCaseRepository = userCaseRepository;
        this.notificationSettingsRepository = notificationSettingsRepository;
        this.portalQueryService = portalQueryService;
        this.caseMonitoringService = caseMonitoringService;
    }

    public List<CourtCase> getAllCases() {
        return courtCaseRepository.findAll();
    }

    public List<CourtCase> getCasesForUser(String username) {
        return userCaseRepository.findByUserUsername(username)
                .stream()
                .map(UserCase::getCourtCase)
                .collect(Collectors.toList());
    }

    public List<CourtCase> getCasesForUserWithFilters(String username, String search, String status, 
                                                      Boolean monitoringEnabled, String courtName, String sortBy) {
        List<CourtCase> cases = userCaseRepository.findCasesWithFilters(username, search, status, monitoringEnabled, courtName, sortBy)
                .stream()
                .map(UserCase::getCourtCase)
                .collect(Collectors.toList());
        
        // Apply sorting in Java (simpler than complex JPQL CASE statements)
        if (sortBy != null && !sortBy.isEmpty()) {
            switch (sortBy) {
                case "caseNumber":
                    cases.sort((a, b) -> {
                        if (a.getCaseNumber() == null) return 1;
                        if (b.getCaseNumber() == null) return -1;
                        return a.getCaseNumber().compareTo(b.getCaseNumber());
                    });
                    break;
                case "status":
                    cases.sort((a, b) -> {
                        if (a.getStatus() == null) return 1;
                        if (b.getStatus() == null) return -1;
                        return a.getStatus().compareTo(b.getStatus());
                    });
                    break;
                case "lastUpdated":
                default:
                    cases.sort((a, b) -> {
                        if (a.getLastUpdated() == null) return 1;
                        if (b.getLastUpdated() == null) return -1;
                        return b.getLastUpdated().compareTo(a.getLastUpdated()); // Descending
                    });
                    break;
            }
        } else {
            // Default: sort by lastUpdated descending
            cases.sort((a, b) -> {
                if (a.getLastUpdated() == null) return 1;
                if (b.getLastUpdated() == null) return -1;
                return b.getLastUpdated().compareTo(a.getLastUpdated());
            });
        }
        
        return cases;
    }

    public Optional<CourtCase> getCaseById(Long id) {
        return courtCaseRepository.findById(id);
    }

    public CourtCase createCase(CreateCaseRequestDto request) throws PortalQueryException {
        // 1. Check if case already exists
        Optional<CourtCase> existingCaseOpt = courtCaseRepository.findByCaseNumber(request.getCaseNumber());
        if (existingCaseOpt.isPresent()) {
            // Case exists, return it (controller will check if user already has it)
            return existingCaseOpt.get();
        }

        // 2. Fetch from SOAP
        CaseDetailsDto externalData = portalQueryService.fetchCaseDetails(request.getCaseNumber(), request.getInstitution());

        if (externalData == null || externalData.getNumber() == null) {
            throw new IllegalArgumentException("Case could not be fetched from portal or response is incomplete.");
        }

        CourtCase courtCase = new CourtCase();
        // TODO handle enums
        courtCase.setCaseNumber(externalData.getNumber());
        courtCase.setImposedName(request.getCaseName());
        courtCase.setCourtName(externalData.getInstitution());
        courtCase.setStatus(externalData.getProceduralStage());
        courtCase.setCategory(externalData.getCaseCategory());
        courtCase.setDepartment(externalData.getDepartment());
        courtCase.setSubject(externalData.getSubject());
        courtCase.setProceduralStage(externalData.getProceduralStage());

        // Must be a parameter
        courtCase.setMonitoringEnabled(true);

        List<Hearing> hearings = externalData.getHearings().stream()
                .map(h -> {
                    Hearing hearing = new Hearing();
                    hearing.setCourtCase(courtCase);
                    hearing.setHearingDate(parseDate(h.getDate(), h.getTime()));
                    hearing.setSolution(h.getSolution());
                    hearing.setDescription(h.getSummary());
                    hearing.setJudicialPanel(h.getJudicialPanel());
                    hearing.setPronouncementDate(parseDate(h.getDate(), h.getTime()));

                    return hearing;
                })
                .collect(Collectors.toList());

        List<Party> parties = externalData.getParties().stream()
                .map(p -> {
                    Party party = new Party();
                    party.setCourtCase(courtCase);
                    party.setName(p.getName());
                    party.setRole(p.getRole());

                    return party;
                })
                .collect(Collectors.toList());

        courtCase.setHearings(hearings);
        courtCase.setParties(parties);

        return courtCaseRepository.save(courtCase);
    }

    public void saveUserCase(String username, CourtCase courtCase) {
        // Check if user already has this case
        if (userCaseRepository.findByUserUsernameAndCaseId(username, courtCase.getId()).isPresent()) {
            throw new CaseAlreadyExistsException("Case " + courtCase.getCaseNumber() + " already exists in your list");
        }
        
        User user = this.userRepository.findByUsername(username).orElseThrow();
        System.out.println("EMMAIL " + user.getEmail());
        UserCase userCase = new UserCase();
        userCase.setUser(user);
        userCase.setCourtCase(courtCase);

        userCaseRepository.save(userCase);
    }

    public void removeCaseFromUser(String username, Long caseId) {
        // Find the UserCase link for this user and case
        UserCase userCase = userCaseRepository.findByUserUsernameAndCaseId(username, caseId)
                .orElseThrow(() -> new IllegalArgumentException("Case not found in user's list"));
        
        // Delete only the UserCase link (not the case itself)
        userCaseRepository.delete(userCase);
        
        // Note: The case itself remains in the database even if no users have it
        // This allows other users to still access it if they had it, or it can be re-added later
    }

    private LocalDateTime parseDate(String rawDate, String rawTime) {
        try {
            // If rawDate is a full ISO datetime
            if (rawDate.contains("T") && rawDate.length() > 10) {
                return LocalDateTime.parse(rawDate);
            }

            // If only date and time separated
            return LocalDateTime.parse(rawDate + "T" + rawTime, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Failed to parse date/time: " + rawDate + " " + rawTime, e);
        }
    }

    public CaseDetailsDto fetchCaseDetailsFromPortal(String caseNumber, String institution) throws PortalQueryException {
        return portalQueryService.fetchCaseDetails(caseNumber, institution);
    }

    // Refetch data from portal and update saved case
    public CourtCase refetchAndUpdateCase(Long id) throws PortalQueryException {
        CourtCase existingCase = courtCaseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + id));

        CaseDetailsDto externalData = portalQueryService.fetchCaseDetails(existingCase.getCaseNumber(), existingCase.getCourtName());

        if (externalData == null || externalData.getNumber() == null) {
            throw new IllegalArgumentException("Failed to fetch case data from portal");
        }

        // Update fields (similar to createCase)
        existingCase.setStatus(externalData.getProceduralStage());
        existingCase.setCategory(externalData.getCaseCategory());
        existingCase.setDepartment(externalData.getDepartment());
        existingCase.setSubject(externalData.getSubject());
        existingCase.setProceduralStage(externalData.getProceduralStage());

        // TODO: Update hearings and parties if needed

        return courtCaseRepository.save(existingCase);
    }

    // Activate monitoring with notification interval
    public CourtCase activateMonitoring(Long id, int notificationIntervalMinutes) {
        if (notificationIntervalMinutes <= 0) {
            throw new IllegalArgumentException("Notification interval must be positive");
        }

        CourtCase courtCase = courtCaseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + id));

        // Use the new monitoring service
        caseMonitoringService.startMonitoringCase(id, notificationIntervalMinutes);

        return courtCaseRepository.findById(id).orElse(courtCase);
    }

    // Deactivate monitoring
    public CourtCase deactivateMonitoring(Long id) {
        CourtCase courtCase = courtCaseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + id));

        // Use the new monitoring service
        caseMonitoringService.stopMonitoringCase(id);

        return courtCaseRepository.findById(id).orElse(courtCase);
    }

    // Update notification settings (interval, custom name)
    public CourtCase updateNotificationSettings(Long id, Integer notificationIntervalMinutes, String customName) {
        CourtCase courtCase = courtCaseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + id));

        // Create or update notification settings
        NotificationSettings settings = notificationSettingsRepository.findByCourtCaseId(id)
                .orElse(new NotificationSettings());
        
        settings.setCourtCase(courtCase);
        if (notificationIntervalMinutes != null) {
            settings.setNotificationIntervalMinutes(notificationIntervalMinutes);
        }
        
        notificationSettingsRepository.save(settings);
        
        // Update custom name in UserCase if provided
        if (customName != null && !customName.trim().isEmpty()) {
            // Find the UserCase for this case and update custom title
            // This would need to be implemented based on which user is making the request
            // For now, we'll just save the settings
        }

        return courtCaseRepository.findById(id).orElse(courtCase);
    }
}


