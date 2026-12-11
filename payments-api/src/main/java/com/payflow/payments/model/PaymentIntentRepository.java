package com.payflow.payments.model;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, String> {

    Optional<PaymentIntent> findByIdAndMerchantId(String id, String merchantId);

    // row lock so two requests can't capture/refund the same payment at once
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentIntent p where p.id = :id and p.merchantId = :merchantId")
    Optional<PaymentIntent> lockById(String id, String merchantId);

    List<PaymentIntent> findByMerchantIdOrderByCreatedAtDesc(String merchantId, Pageable page);

    List<PaymentIntent> findByMerchantIdAndStatusOrderByCreatedAtDesc(String merchantId, String status, Pageable page);

    List<PaymentIntent> findByAmountCapturedGreaterThan(long amount);

    @Query(value = "select count(*) from (select 1 from payment_intents where idempotency_key is not null "
            + "group by merchant_id, idempotency_key having count(*) > 1) d", nativeQuery = true)
    long countDuplicateKeys();
}
