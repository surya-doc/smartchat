package com.smartchat.smartchat.repository;

import com.smartchat.smartchat.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByCheckoutSessionId(String checkoutSessionId);

    /** Locks the row (SELECT ... FOR UPDATE) so two webhooks for one payment are handled one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.checkoutSessionId = :sessionId")
    Optional<Payment> findForUpdateByCheckoutSessionId(@Param("sessionId") String sessionId);

    /** Same lock, by our own payment id (Razorpay's checkout reports back with it). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> findForUpdateById(@Param("id") Long id);

    List<Payment> findTop50ByUser_IdOrderByCreatedAtDescIdDesc(Long userId);

    /** A checkout the user started a moment ago and hasn't finished, to reuse on a double click. */
    Optional<Payment> findFirstByUser_IdAndPlanAndStatusAndCreatedAtAfterOrderByIdDesc(
            Long userId, String plan, Payment.PaymentStatus status, LocalDateTime after);

    /**
     * Records a webhook event id. Returns 1 the first time and 0 for a repeat (INSERT IGNORE skips
     * the duplicate primary key), so a redelivered event is detected without an exception that
     * would mark the transaction for rollback.
     */
    @Modifying
    @Query(value = "INSERT IGNORE INTO payment_webhook_events (event_id, event_type) VALUES (:eventId, :eventType)",
            nativeQuery = true)
    int recordWebhookEvent(@Param("eventId") String eventId, @Param("eventType") String eventType);
}
