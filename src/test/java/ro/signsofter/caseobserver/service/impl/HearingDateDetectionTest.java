package ro.signsofter.caseobserver.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import ro.signsofter.caseobserver.entity.Hearing;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for hearing date detection logic in CaseMonitoringServiceImpl.
 * Tests focus on detecting new future hearings and ensuring past hearings are ignored.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Hearing Date Detection Tests")
class HearingDateDetectionTest {

    @InjectMocks
    private CaseMonitoringServiceImpl caseMonitoringService;

    private LocalDateTime now;
    private LocalDateTime tomorrow;
    private LocalDateTime nextWeek;
    private LocalDateTime yesterday;

    @BeforeEach
    void setUp() {
        now = LocalDateTime.now();
        tomorrow = now.plusDays(1);
        nextWeek = now.plusDays(7);
        yesterday = now.minusDays(1);
    }

    // ========== getFutureHearingDates() Tests ==========

    @Test
    @DisplayName("Should return empty list when no hearings exist")
    void getFutureHearingDates_NoHearings_ReturnsEmpty() {
        List<Hearing> hearings = Collections.emptyList();
        
        List<LocalDateTime> result = invokeGetFutureHearingDates(hearings);
        
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("Should return empty list when hearings is null")
    void getFutureHearingDates_NullHearings_ReturnsEmpty() {
        List<LocalDateTime> result = invokeGetFutureHearingDates(null);
        
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("Should filter out past hearings and return only future ones")
    void getFutureHearingDates_MixedPastAndFuture_ReturnsOnlyFuture() {
        Hearing pastHearing = createHearing(yesterday);
        Hearing futureHearing1 = createHearing(tomorrow);
        Hearing futureHearing2 = createHearing(nextWeek);
        
        List<Hearing> hearings = Arrays.asList(pastHearing, futureHearing1, futureHearing2);
        
        List<LocalDateTime> result = invokeGetFutureHearingDates(hearings);
        
        assertEquals(2, result.size());
        assertTrue(result.contains(tomorrow));
        assertTrue(result.contains(nextWeek));
        assertFalse(result.contains(yesterday));
    }

    @Test
    @DisplayName("Should return sorted list (earliest first)")
    void getFutureHearingDates_MultipleFutureHearings_ReturnsSorted() {
        Hearing hearing1 = createHearing(nextWeek);
        Hearing hearing2 = createHearing(tomorrow);
        Hearing hearing3 = createHearing(now.plusDays(3));
        
        List<Hearing> hearings = Arrays.asList(hearing1, hearing2, hearing3);
        
        List<LocalDateTime> result = invokeGetFutureHearingDates(hearings);
        
        assertEquals(3, result.size());
        assertEquals(tomorrow, result.get(0));
        assertEquals(now.plusDays(3), result.get(1));
        assertEquals(nextWeek, result.get(2));
    }

    @Test
    @DisplayName("Should ignore null hearing dates")
    void getFutureHearingDates_NullHearingDate_IgnoresNull() {
        Hearing hearingWithNull = new Hearing();
        hearingWithNull.setHearingDate(null);
        Hearing futureHearing = createHearing(tomorrow);
        
        List<Hearing> hearings = Arrays.asList(hearingWithNull, futureHearing);
        
        List<LocalDateTime> result = invokeGetFutureHearingDates(hearings);
        
        assertEquals(1, result.size());
        assertEquals(tomorrow, result.get(0));
    }

    // ========== hasNewFutureHearing() Tests ==========

    @Test
    @DisplayName("Should detect new future hearing when portal has hearing not in current case")
    void hasNewFutureHearing_NewHearingInPortal_ReturnsTrue() {
        List<LocalDateTime> current = Arrays.asList(tomorrow);
        List<LocalDateTime> portal = Arrays.asList(tomorrow, nextWeek);
        
        boolean result = invokeHasNewFutureHearing(current, portal);
        
        assertTrue(result, "Should detect new hearing on nextWeek");
    }

    @Test
    @DisplayName("Should detect new hearing when current has no future hearings")
    void hasNewFutureHearing_NoCurrentHearings_NewInPortal_ReturnsTrue() {
        List<LocalDateTime> current = Collections.emptyList();
        List<LocalDateTime> portal = Arrays.asList(tomorrow);
        
        boolean result = invokeHasNewFutureHearing(current, portal);
        
        assertTrue(result, "Should detect new hearing when current has none");
    }

    @Test
    @DisplayName("Should not detect new hearing when all portal hearings exist in current")
    void hasNewFutureHearing_NoNewHearings_ReturnsFalse() {
        List<LocalDateTime> current = Arrays.asList(tomorrow, nextWeek);
        List<LocalDateTime> portal = Arrays.asList(tomorrow, nextWeek);
        
        boolean result = invokeHasNewFutureHearing(current, portal);
        
        assertFalse(result, "Should not detect new hearing when all exist");
    }

    @Test
    @DisplayName("Should return false when portal has no future hearings")
    void hasNewFutureHearing_PortalEmpty_ReturnsFalse() {
        List<LocalDateTime> current = Arrays.asList(tomorrow);
        List<LocalDateTime> portal = Collections.emptyList();
        
        boolean result = invokeHasNewFutureHearing(current, portal);
        
        assertFalse(result, "Should return false when portal has no hearings");
    }

    @Test
    @DisplayName("Should handle date tolerance correctly (same hearing within 1 minute)")
    void hasNewFutureHearing_SameHearingWithTolerance_ReturnsFalse() {
        LocalDateTime date1 = tomorrow;
        LocalDateTime date2 = tomorrow.plusSeconds(30); // 30 seconds difference
        
        List<LocalDateTime> current = Arrays.asList(date1);
        List<LocalDateTime> portal = Arrays.asList(date2);
        
        boolean result = invokeHasNewFutureHearing(current, portal);
        
        assertFalse(result, "Should treat dates within 1 minute as same hearing");
    }

    @Test
    @DisplayName("Should detect new hearing when dates differ by more than 1 minute")
    void hasNewFutureHearing_DifferentDates_ReturnsTrue() {
        LocalDateTime date1 = tomorrow;
        LocalDateTime date2 = tomorrow.plusMinutes(2); // 2 minutes difference
        
        List<LocalDateTime> current = Arrays.asList(date1);
        List<LocalDateTime> portal = Arrays.asList(date2);
        
        boolean result = invokeHasNewFutureHearing(current, portal);
        
        assertTrue(result, "Should detect different hearing when dates differ by >1 minute");
    }

    // ========== areDatesEqual() Tests ==========

    @Test
    @DisplayName("Should return true when both dates are null")
    void areDatesEqual_BothNull_ReturnsTrue() {
        boolean result = invokeAreDatesEqual(null, null);
        assertTrue(result);
    }

    @Test
    @DisplayName("Should return false when one date is null and other is not")
    void areDatesEqual_OneNull_ReturnsFalse() {
        assertFalse(invokeAreDatesEqual(null, tomorrow));
        assertFalse(invokeAreDatesEqual(tomorrow, null));
    }

    @Test
    @DisplayName("Should return true when dates are equal")
    void areDatesEqual_SameDates_ReturnsTrue() {
        boolean result = invokeAreDatesEqual(tomorrow, tomorrow);
        assertTrue(result);
    }

    @Test
    @DisplayName("Should return false when dates are different")
    void areDatesEqual_DifferentDates_ReturnsFalse() {
        boolean result = invokeAreDatesEqual(tomorrow, nextWeek);
        assertFalse(result);
    }

    // ========== Helper Methods ==========

    private Hearing createHearing(LocalDateTime date) {
        Hearing hearing = new Hearing();
        hearing.setHearingDate(date);
        return hearing;
    }

    // Use reflection to access private methods for testing
    @SuppressWarnings("unchecked")
    private List<LocalDateTime> invokeGetFutureHearingDates(List<Hearing> hearings) {
        try {
            java.lang.reflect.Method method = CaseMonitoringServiceImpl.class
                    .getDeclaredMethod("getFutureHearingDates", List.class);
            method.setAccessible(true);
            return (List<LocalDateTime>) method.invoke(caseMonitoringService, hearings);
        } catch (Exception e) {
            throw new RuntimeException("Failed to invoke getFutureHearingDates", e);
        }
    }

    private boolean invokeHasNewFutureHearing(List<LocalDateTime> current, List<LocalDateTime> portal) {
        try {
            java.lang.reflect.Method method = CaseMonitoringServiceImpl.class
                    .getDeclaredMethod("hasNewFutureHearing", List.class, List.class);
            method.setAccessible(true);
            return (boolean) method.invoke(caseMonitoringService, current, portal);
        } catch (Exception e) {
            throw new RuntimeException("Failed to invoke hasNewFutureHearing", e);
        }
    }

    private boolean invokeAreDatesEqual(LocalDateTime date1, LocalDateTime date2) {
        try {
            java.lang.reflect.Method method = CaseMonitoringServiceImpl.class
                    .getDeclaredMethod("areDatesEqual", LocalDateTime.class, LocalDateTime.class);
            method.setAccessible(true);
            return (boolean) method.invoke(caseMonitoringService, date1, date2);
        } catch (Exception e) {
            throw new RuntimeException("Failed to invoke areDatesEqual", e);
        }
    }
}

