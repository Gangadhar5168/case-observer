package ro.signsofter.caseobserver.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import ro.signsofter.caseobserver.entity.Notification;

import java.util.List;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {
    List<Notification> findByUserIdOrderBySentAtDesc(Long userId);
    List<Notification> findByCourtCaseIdOrderBySentAtDesc(Long courtCaseId);
    
    // Query methods for filtering by read status
    List<Notification> findByUserIdAndReadAtIsNullOrderBySentAtDesc(Long userId);
    List<Notification> findByUserIdAndReadAtIsNotNullOrderBySentAtDesc(Long userId);
    long countByUserIdAndReadAtIsNull(Long userId);
}