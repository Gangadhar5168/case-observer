package ro.signsofter.caseobserver.service.impl;

import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ro.signsofter.caseobserver.entity.CourtCase;
import ro.signsofter.caseobserver.entity.Hearing;
import ro.signsofter.caseobserver.entity.NotificationSettings;
import ro.signsofter.caseobserver.entity.UserCase;
import ro.signsofter.caseobserver.exception.portal.PortalQueryException;
import ro.signsofter.caseobserver.external.PortalQueryService;
import ro.signsofter.caseobserver.external.dto.caseResponse.CaseDetailsDto;
import ro.signsofter.caseobserver.repository.CourtCaseRepository;
import ro.signsofter.caseobserver.repository.NotificationSettingsRepository;
import ro.signsofter.caseobserver.repository.UserCaseRepository;
import ro.signsofter.caseobserver.service.CaseMonitoringService;
import ro.signsofter.caseobserver.service.NotificationService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class CaseMonitoringServiceImpl implements CaseMonitoringService {

    private static final Logger log = LoggerFactory.getLogger(CaseMonitoringServiceImpl.class);

    @Autowired
    private NotificationSettingsRepository notificationSettingsRepository;
    
    @Autowired
    private CourtCaseRepository courtCaseRepository;
    
    @Autowired
    private UserCaseRepository userCaseRepository;
    
    @Autowired
    private PortalQueryService portalQueryService;
    
    @Autowired
    private NotificationService notificationService;

    @Override
    @Scheduled(fixedRate = 300000) // Run every 5 minutes
    public void checkAllMonitoredCases() {
        log.info("Starting scheduled case monitoring check");
        
        try {
            List<NotificationSettings> settingsToCheck = notificationSettingsRepository.findSettingsReadyForCheck(LocalDateTime.now());
            
            log.debug("Found {} cases ready for monitoring check", settingsToCheck.size());
            
            for (NotificationSettings settings : settingsToCheck) {
                try {
                    checkCaseForUpdates(settings.getCourtCase().getId());
                } catch (Exception e) {
                    log.error("Error checking case {}: {}", settings.getCourtCase().getId(), e.getMessage(), e);
                }
            }
            
            log.info("Completed scheduled case monitoring check");
        } catch (Exception e) {
            log.error("Error in scheduled monitoring check: {}", e.getMessage(), e);
        }
    }

    @Override
    @Transactional
    public void checkCaseForUpdates(Long caseId) throws PortalQueryException {
        // Fetch the case normally
        CourtCase courtCase = courtCaseRepository.findById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + caseId));
        
        // Explicitly initialize the lazy collections within the transaction
        // This prevents LazyInitializationException when accessing them later
        // Hibernate.initialize() forces the collections to be loaded while the session is still open
        Hibernate.initialize(courtCase.getHearings());
        Hibernate.initialize(courtCase.getParties());
        
        if (!courtCase.getMonitoringEnabled()) {
            log.debug("Case {} monitoring is disabled, skipping check", caseId);
            return;
        }
        
        NotificationSettings settings = notificationSettingsRepository.findByCourtCaseId(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Notification settings not found for case " + caseId));
        
        log.debug("Checking case {} ({}) for updates", caseId, courtCase.getCaseNumber());
        
        // Fetch latest data from portal
        CaseDetailsDto latestData = portalQueryService.fetchCaseDetails(courtCase.getCaseNumber(), courtCase.getCourtName());
        
        if (latestData == null) {
            log.warn("Failed to fetch latest data for case {}", caseId);
            return;
        }
        
        // Get all future hearing dates from existing case (only upcoming hearings)
        List<LocalDateTime> currentFutureHearingDates = getFutureHearingDates(courtCase.getHearings());
        
        // Get all future hearing dates from portal data (only upcoming hearings)
        List<LocalDateTime> newFutureHearingDates = getFutureHearingDatesFromPortal(latestData);
        
        // Find the next hearing date (earliest) for notification message
        LocalDateTime currentNextHearingDate = currentFutureHearingDates.isEmpty() ? null : currentFutureHearingDates.get(0);
        LocalDateTime newNextHearingDate = newFutureHearingDates.isEmpty() ? null : newFutureHearingDates.get(0);
        
        // Check if there's a new future hearing (not just a date change)
        // A new hearing is one that exists in portal but not in current case
        boolean hasNewFutureHearing = hasNewFutureHearing(currentFutureHearingDates, newFutureHearingDates);
        
        // Also check if the next hearing date changed (moved earlier/later or cancelled)
        boolean nextHearingDateChanged = !areDatesEqual(currentNextHearingDate, newNextHearingDate);
        
        if (hasNewFutureHearing || nextHearingDateChanged) {
            log.info("Hearing change detected for case {}: current next={}, new next={}, has new hearing={}", 
                    caseId, currentNextHearingDate, newNextHearingDate, hasNewFutureHearing);
            
            // Get all users monitoring this case
            List<UserCase> userCases = userCaseRepository.findByCourtCaseId(caseId);
            
            for (UserCase userCase : userCases) {
                // Only send if user has hearing notifications enabled
                if (settings.getNotifyOnHearingChanges()) {
                    notificationService.sendHearingDateNotification(
                        userCase.getUser(), 
                        courtCase, 
                        newNextHearingDate, 
                        currentNextHearingDate, 
                        settings
                    );
                }
            }
            
            // Update the case with latest data (including hearings)
            updateCaseWithLatestData(courtCase, latestData);
        } else {
            log.debug("No hearing change detected for case {}", caseId);
            // Still update basic fields even if hearing didn't change
            updateCaseBasicFields(courtCase, latestData);
            courtCaseRepository.save(courtCase); // Save after updating basic fields
        }
        
        // Update last checked time and schedule next check
        settings.setLastCheckedAt(LocalDateTime.now());
        settings.calculateNextCheckTime();
        notificationSettingsRepository.save(settings);
        
        log.debug("Completed check for case {}, next check scheduled for {}", caseId, settings.getNextCheckAt());
    }

    @Override
    @Transactional
    public void startMonitoringCase(Long caseId, Integer notificationIntervalMinutes) {
        CourtCase courtCase = courtCaseRepository.findById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + caseId));
        
        // Enable monitoring on the case
        courtCase.setMonitoringEnabled(true);
        courtCaseRepository.save(courtCase);
        
        // Create or update notification settings
        NotificationSettings settings = notificationSettingsRepository.findByCourtCaseId(caseId)
                .orElse(new NotificationSettings());
        
        settings.setCourtCase(courtCase);
        settings.setNotificationIntervalMinutes(notificationIntervalMinutes);
        settings.setLastCheckedAt(LocalDateTime.now());
        settings.calculateNextCheckTime();
        
        notificationSettingsRepository.save(settings);
        
        log.info("Started monitoring case {} with {} minute intervals", caseId, notificationIntervalMinutes);
    }

    @Override
    @Transactional
    public void stopMonitoringCase(Long caseId) {
        CourtCase courtCase = courtCaseRepository.findById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + caseId));
        
        // Disable monitoring on the case
        courtCase.setMonitoringEnabled(false);
        courtCaseRepository.save(courtCase);
        
        log.info("Stopped monitoring case {}", caseId);
    }

    @Override
    @Transactional
    public void updateNotificationSettings(Long caseId, NotificationSettings newSettings) {
        NotificationSettings existingSettings = notificationSettingsRepository.findByCourtCaseId(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Notification settings not found for case " + caseId));
        
        // Update settings
        existingSettings.setNotificationIntervalMinutes(newSettings.getNotificationIntervalMinutes());
        existingSettings.setEmailEnabled(newSettings.getEmailEnabled());
        existingSettings.setSmsEnabled(newSettings.getSmsEnabled());
        existingSettings.setNotifyOnHearingChanges(newSettings.getNotifyOnHearingChanges());
        existingSettings.setNotifyOnStatusChanges(newSettings.getNotifyOnStatusChanges());
        existingSettings.setNotifyOnPartyChanges(newSettings.getNotifyOnPartyChanges());
        existingSettings.setNotifyOnProceduralStageChanges(newSettings.getNotifyOnProceduralStageChanges());
        
        // Recalculate next check time if interval changed
        if (!existingSettings.getNotificationIntervalMinutes().equals(newSettings.getNotificationIntervalMinutes())) {
            existingSettings.calculateNextCheckTime();
        }
        
        notificationSettingsRepository.save(existingSettings);
        
        log.info("Updated notification settings for case {}", caseId);
    }

    @Override
    public List<NotificationSettings> getActiveMonitoringSettings() {
        return notificationSettingsRepository.findAllActiveMonitoringSettings();
    }

    @Override
    public boolean isCaseBeingMonitored(Long caseId) {
        Optional<NotificationSettings> settings = notificationSettingsRepository.findByCourtCaseId(caseId);
        return settings.isPresent() && settings.get().getCourtCase().getMonitoringEnabled();
    }

    @Override
    @Transactional
    public void scheduleNextCheck(Long caseId) {
        NotificationSettings settings = notificationSettingsRepository.findByCourtCaseId(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Notification settings not found for case " + caseId));
        
        settings.calculateNextCheckTime();
        notificationSettingsRepository.save(settings);
        
        log.debug("Scheduled next check for case {} at {}", caseId, settings.getNextCheckAt());
    }
    
    /**
     * Gets all future hearing dates from existing hearings (sorted, earliest first).
     * Only includes hearings in the future (after now).
     * Returns empty list if no future hearings exist.
     */
    private List<LocalDateTime> getFutureHearingDates(List<Hearing> hearings) {
        if (hearings == null || hearings.isEmpty()) {
            return new java.util.ArrayList<>();
        }
        
        LocalDateTime now = LocalDateTime.now();
        return hearings.stream()
                .map(Hearing::getHearingDate)
                .filter(date -> date != null && date.isAfter(now))
                .sorted()
                .collect(java.util.stream.Collectors.toList());
    }
    
    /**
     * Gets all future hearing dates from portal data (sorted, earliest first).
     * Only includes hearings in the future (after now).
     * Returns empty list if no future hearings exist.
     */
    private List<LocalDateTime> getFutureHearingDatesFromPortal(CaseDetailsDto latestData) {
        if (latestData == null || latestData.getHearings() == null || latestData.getHearings().isEmpty()) {
            return new java.util.ArrayList<>();
        }
        
        LocalDateTime now = LocalDateTime.now();
        return latestData.getHearings().stream()
                .map(h -> parseHearingDate(h.getDate(), h.getTime()))
                .filter(date -> date != null && date.isAfter(now))
                .sorted()
                .collect(java.util.stream.Collectors.toList());
    }
    
    /**
     * Checks if there's a new future hearing in portal data that doesn't exist in current case.
     * A new hearing is one that exists in newFutureHearingDates but not in currentFutureHearingDates.
     * 
     * @param currentFutureHearingDates List of future hearing dates from current case (sorted)
     * @param newFutureHearingDates List of future hearing dates from portal (sorted)
     * @return true if there's at least one new future hearing
     */
    private boolean hasNewFutureHearing(List<LocalDateTime> currentFutureHearingDates, List<LocalDateTime> newFutureHearingDates) {
        if (newFutureHearingDates.isEmpty()) {
            return false; // No new hearings if portal has none
        }
        
        // If current has no future hearings, any future hearing from portal is new
        if (currentFutureHearingDates.isEmpty()) {
            return true;
        }
        
        // Check if any hearing in portal doesn't exist in current case
        // We compare dates with a small tolerance (1 minute) to handle time precision differences
        for (LocalDateTime newDate : newFutureHearingDates) {
            boolean existsInCurrent = currentFutureHearingDates.stream()
                    .anyMatch(currentDate -> areDatesEqualWithinTolerance(currentDate, newDate, 1));
            
            if (!existsInCurrent) {
                log.debug("New future hearing detected: {}", newDate);
                return true; // Found a new hearing
            }
        }
        
        return false; // No new hearings found
    }
    
    /**
     * Compares two dates with a tolerance (in minutes).
     * Useful for comparing hearing dates that might have slight time differences.
     */
    private boolean areDatesEqualWithinTolerance(LocalDateTime date1, LocalDateTime date2, long toleranceMinutes) {
        if (date1 == null && date2 == null) {
            return true;
        }
        if (date1 == null || date2 == null) {
            return false;
        }
        
        long diffMinutes = java.time.Duration.between(date1, date2).abs().toMinutes();
        return diffMinutes <= toleranceMinutes;
    }
    
    /**
     * Parses hearing date from portal DTO format.
     */
    private LocalDateTime parseHearingDate(String date, String time) {
        if (date == null || date.isEmpty()) {
            return null;
        }
        
        try {
            // If date is already a full ISO datetime
            if (date.contains("T") && date.length() > 10) {
                return LocalDateTime.parse(date);
            }
            
            // Parse date and time separately
            if (time == null || time.isEmpty()) {
                time = "00:00";
            }
            
            // Format: "yyyy-MM-dd" + "HH:mm"
            String dateTimeStr = date + "T" + time;
            return LocalDateTime.parse(dateTimeStr, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
        } catch (Exception e) {
            log.warn("Failed to parse hearing date: {} {}", date, time, e);
            return null;
        }
    }
    
    /**
     * Compares two dates, treating null as equal to null.
     */
    private boolean areDatesEqual(LocalDateTime date1, LocalDateTime date2) {
        if (date1 == null && date2 == null) {
            return true;
        }
        if (date1 == null || date2 == null) {
            return false;
        }
        return date1.equals(date2);
    }
    
    /**
     * Updates only basic fields of the case (not hearings/parties).
     * Does NOT save the entity - caller is responsible for saving.
     */
    private void updateCaseBasicFields(CourtCase courtCase, CaseDetailsDto latestData) {
        courtCase.setStatus(latestData.getProceduralStage());
        courtCase.setCategory(latestData.getCaseCategory());
        courtCase.setDepartment(latestData.getDepartment());
        courtCase.setSubject(latestData.getSubject());
        courtCase.setProceduralStage(latestData.getProceduralStage());
        // Note: No save here - caller should save after all updates
    }
    
    /**
     * Updates the case with latest data including hearings.
     * This is called when hearing date changes.
     */
    private void updateCaseWithLatestData(CourtCase courtCase, CaseDetailsDto latestData) {
        // Update basic fields
        updateCaseBasicFields(courtCase, latestData);
        
        // Update hearings - replace all hearings with latest from portal
        // This is simplified: we just replace all hearings rather than doing complex diff
        // We create a new ArrayList to avoid UnsupportedOperationException with Hibernate collections
        List<Hearing> newHearings = latestData.getHearings().stream()
                .map(h -> {
                    Hearing hearing = new Hearing();
                    hearing.setCourtCase(courtCase);
                    hearing.setHearingDate(parseHearingDate(h.getDate(), h.getTime()));
                    hearing.setPronouncementDate(parseHearingDate(h.getPronouncementDate(), null));
                    hearing.setSolution(h.getSolution());
                    hearing.setDescription(h.getSummary());
                    hearing.setJudicialPanel(h.getJudicialPanel());
                    return hearing;
                })
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        
        // Replace the entire list instead of clearing (avoids UnsupportedOperationException)
        // Hibernate collections might not support clear(), so we set a new ArrayList
        courtCase.setHearings(newHearings);
        
        courtCaseRepository.save(courtCase);
        log.debug("Updated case {} with latest data including {} hearings", courtCase.getId(), newHearings.size());
    }
}
