package ro.signsofter.caseobserver.service.impl;

import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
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
        // Generate correlation ID for this monitoring cycle
        String correlationId = UUID.randomUUID().toString();
        MDC.put("correlationId", correlationId);
        
        long startTime = System.currentTimeMillis();
        int casesChecked = 0;
        int changesDetected = 0;
        int notificationsSent = 0;
        int errors = 0;
        
        log.info("Starting scheduled case monitoring check [correlationId={}]", correlationId);
        
        try {
            List<NotificationSettings> settingsToCheck = notificationSettingsRepository.findSettingsReadyForCheck(LocalDateTime.now());
            
            log.debug("Found {} cases ready for monitoring check [correlationId={}]", 
                    settingsToCheck.size(), correlationId);
            
            for (NotificationSettings settings : settingsToCheck) {
                try {
                    casesChecked++;
                    long caseStartTime = System.currentTimeMillis();
                    
                    boolean changeDetected = checkCaseForUpdates(settings.getCourtCase().getId());
                    
                    if (changeDetected) {
                        changesDetected++;
                        // Count users that would receive notifications
                        List<UserCase> userCases = userCaseRepository.findByCourtCaseId(settings.getCourtCase().getId());
                        int usersToNotify = (int) userCases.stream()
                                .filter(uc -> settings.getNotifyOnHearingChanges())
                                .count();
                        notificationsSent += usersToNotify;
                    }
                    
                    long caseDuration = System.currentTimeMillis() - caseStartTime;
                    log.debug("Case {} check completed in {}ms [correlationId={}]", 
                            settings.getCourtCase().getId(), caseDuration, correlationId);
                            
                } catch (Exception e) {
                    errors++;
                    log.error("Error checking case {} [correlationId={}]: {}", 
                            settings.getCourtCase().getId(), correlationId, e.getMessage(), e);
                }
            }
            
            long totalDuration = System.currentTimeMillis() - startTime;
            log.info("Completed scheduled case monitoring check [correlationId={}, duration={}ms, checked={}, changes={}, notifications={}, errors={}]", 
                    correlationId, totalDuration, casesChecked, changesDetected, notificationsSent, errors);
                    
        } catch (Exception e) {
            errors++;
            long totalDuration = System.currentTimeMillis() - startTime;
            log.error("Error in scheduled monitoring check [correlationId={}, duration={}ms]: {}", 
                    correlationId, totalDuration, e.getMessage(), e);
        } finally {
            MDC.remove("correlationId");
        }
    }
    

    @Override
    @Transactional
    public boolean checkCaseForUpdates(Long caseId) throws PortalQueryException {
        // Fetch the case normally
        CourtCase courtCase = courtCaseRepository.findById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + caseId));
        
        // Explicitly initialize the lazy collections within the transaction
        // This prevents LazyInitializationException when accessing them later
        // Hibernate.initialize() forces the collections to be loaded while the session is still open
        Hibernate.initialize(courtCase.getHearings());
        Hibernate.initialize(courtCase.getParties());
        
        if (!courtCase.getMonitoringEnabled()) {
            log.debug("Case {} monitoring is disabled, skipping check [correlationId={}]", 
                    caseId, MDC.get("correlationId"));
            return false;
        }
        
        NotificationSettings settings = notificationSettingsRepository.findByCourtCaseId(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Notification settings not found for case " + caseId));
        
        log.debug("Checking case {} (caseNumber={}, courtName={}) for updates [correlationId={}]", 
                caseId, courtCase.getCaseNumber(), courtCase.getCourtName(), MDC.get("correlationId"));
        
        // Fetch latest data from portal
        long portalFetchStart = System.currentTimeMillis();
        CaseDetailsDto latestData = portalQueryService.fetchCaseDetails(courtCase.getCaseNumber(), courtCase.getCourtName());
        long portalFetchDuration = System.currentTimeMillis() - portalFetchStart;
        
        if (latestData == null) {
            log.warn("Failed to fetch latest data for case {} (caseNumber={}, courtName={}) [correlationId={}, portalFetchDuration={}ms]", 
                    caseId, courtCase.getCaseNumber(), courtCase.getCourtName(), 
                    MDC.get("correlationId"), portalFetchDuration);
            return false;
        }
        
        log.debug("Portal data fetched for case {} in {}ms [correlationId={}]", 
                caseId, portalFetchDuration, MDC.get("correlationId"));
        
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
        // Use tolerance-based comparison to handle precision differences (portal has minute precision, 
        // existing dates might have nanosecond precision)
        boolean nextHearingDateChanged = !areDatesEqualWithinTolerance(currentNextHearingDate, newNextHearingDate, 1);
        
        if (hasNewFutureHearing || nextHearingDateChanged) {
            log.info("Hearing change detected for case {} (caseNumber={}): current next={}, new next={}, has new hearing={} [correlationId={}]", 
                    caseId, courtCase.getCaseNumber(), currentNextHearingDate, newNextHearingDate, 
                    hasNewFutureHearing, MDC.get("correlationId"));
            
            // Get all users monitoring this case
            List<UserCase> userCases = userCaseRepository.findByCourtCaseId(caseId);
            int usersToNotify = 0;
            int usersNotified = 0;
            
            for (UserCase userCase : userCases) {
                // Only send if user has hearing notifications enabled
                if (settings.getNotifyOnHearingChanges()) {
                    usersToNotify++;
                    try {
                        notificationService.sendHearingDateNotification(
                            userCase.getUser(), 
                            courtCase, 
                            newNextHearingDate, 
                            currentNextHearingDate, 
                            settings
                        );
                        usersNotified++;
                    } catch (Exception e) {
                        log.error("Failed to send notification to user {} for case {} [correlationId={}]: {}", 
                                userCase.getUser().getEmail(), caseId, MDC.get("correlationId"), e.getMessage(), e);
                    }
                }
            }
            
            log.info("Notified {}/{} users for case {} (caseNumber={}) [correlationId={}]", 
                    usersNotified, usersToNotify, caseId, courtCase.getCaseNumber(), MDC.get("correlationId"));
            
            // Update the case with latest data (including hearings)
            updateCaseWithLatestData(courtCase, latestData);
            
            // Update last checked time and schedule next check
            settings.setLastCheckedAt(LocalDateTime.now());
            settings.calculateNextCheckTime();
            notificationSettingsRepository.save(settings);
            
            log.debug("Completed check for case {} (caseNumber={}), next check scheduled for {} [correlationId={}]", 
                    caseId, courtCase.getCaseNumber(), settings.getNextCheckAt(), MDC.get("correlationId"));
            
            return true; // Change detected
        } else {
            log.debug("No hearing change detected for case {} (caseNumber={}) [correlationId={}]", 
                    caseId, courtCase.getCaseNumber(), MDC.get("correlationId"));
            // Still update basic fields even if hearing didn't change
            updateCaseBasicFields(courtCase, latestData);
            courtCaseRepository.save(courtCase); // Save after updating basic fields
            
            // Update last checked time and schedule next check
            settings.setLastCheckedAt(LocalDateTime.now());
            settings.calculateNextCheckTime();
            notificationSettingsRepository.save(settings);
            
            log.debug("Completed check for case {} (caseNumber={}), next check scheduled for {} [correlationId={}]", 
                    caseId, courtCase.getCaseNumber(), settings.getNextCheckAt(), MDC.get("correlationId"));
            
            return false; // No change detected
        }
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
        
        log.info("Started monitoring case {} (caseNumber={}) with {} minute intervals [correlationId={}]", 
                caseId, courtCase.getCaseNumber(), notificationIntervalMinutes, MDC.get("correlationId"));
    }

    @Override
    @Transactional
    public void stopMonitoringCase(Long caseId) {
        CourtCase courtCase = courtCaseRepository.findById(caseId)
                .orElseThrow(() -> new IllegalArgumentException("Case not found with id " + caseId));
        
        // Disable monitoring on the case
        courtCase.setMonitoringEnabled(false);
        courtCaseRepository.save(courtCase);
        
        log.info("Stopped monitoring case {} (caseNumber={}) [correlationId={}]", 
                caseId, courtCase.getCaseNumber(), MDC.get("correlationId"));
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
        
        log.info("Updated notification settings for case {} (caseNumber={}) [correlationId={}]", 
                caseId, existingSettings.getCourtCase().getCaseNumber(), MDC.get("correlationId"));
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
        
        log.debug("Scheduled next check for case {} (caseNumber={}) at {} [correlationId={}]", 
                caseId, settings.getCourtCase().getCaseNumber(), settings.getNextCheckAt(), MDC.get("correlationId"));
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
                log.debug("New future hearing detected: {} [correlationId={}]", 
                        newDate, MDC.get("correlationId"));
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
            log.warn("Failed to parse hearing date: {} {} [correlationId={}]: {}", 
                    date, time, MDC.get("correlationId"), e.getMessage());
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
        log.debug("Updated case {} (caseNumber={}) with latest data including {} hearings [correlationId={}]", 
                courtCase.getId(), courtCase.getCaseNumber(), newHearings.size(), MDC.get("correlationId"));
    }
}
