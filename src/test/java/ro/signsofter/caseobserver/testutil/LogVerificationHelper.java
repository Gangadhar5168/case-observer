package ro.signsofter.caseobserver.testutil;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Helper class for verifying log statements in tests.
 * Uses Logback's ListAppender to capture log events.
 */
public class LogVerificationHelper {
    
    private final ListAppender<ILoggingEvent> listAppender;
    private final Logger logger;
    
    public LogVerificationHelper(Class<?> clazz) {
        logger = (Logger) LoggerFactory.getLogger(clazz);
        // Set logger level to TRACE to capture all logs
        logger.setLevel(ch.qos.logback.classic.Level.TRACE);
        // Disable additivity to prevent logs from going to parent loggers
        logger.setAdditive(false);
        listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);
    }
    
    /**
     * Get all log events captured.
     */
    public List<ILoggingEvent> getLogEvents() {
        return listAppender.list;
    }
    
    /**
     * Get log events filtered by level.
     */
    public List<ILoggingEvent> getLogEventsByLevel(ch.qos.logback.classic.Level level) {
        return listAppender.list.stream()
                .filter(event -> event.getLevel().equals(level))
                .collect(Collectors.toList());
    }
    
    /**
     * Get log events that contain the specified text.
     */
    public List<ILoggingEvent> getLogEventsContaining(String text) {
        return listAppender.list.stream()
                .filter(event -> event.getFormattedMessage().contains(text))
                .collect(Collectors.toList());
    }
    
    /**
     * Verify that a log message containing the specified text was logged.
     */
    public boolean hasLogContaining(String text) {
        return listAppender.list.stream()
                .anyMatch(event -> event.getFormattedMessage().contains(text));
    }
    
    /**
     * Verify that a log message with the specified level and containing text was logged.
     */
    public boolean hasLog(ch.qos.logback.classic.Level level, String text) {
        return listAppender.list.stream()
                .anyMatch(event -> event.getLevel().equals(level) && 
                                 event.getFormattedMessage().contains(text));
    }
    
    /**
     * Get the count of log events containing the specified text.
     */
    public long getLogCountContaining(String text) {
        return listAppender.list.stream()
                .filter(event -> event.getFormattedMessage().contains(text))
                .count();
    }
    
    /**
     * Clear all captured log events.
     */
    public void clear() {
        listAppender.list.clear();
    }
    
    /**
     * Stop and remove the appender.
     */
    public void cleanup() {
        logger.detachAppender(listAppender);
        listAppender.stop();
    }
}

