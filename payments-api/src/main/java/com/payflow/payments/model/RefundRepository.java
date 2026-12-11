package com.payflow.payments.model;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RefundRepository extends JpaRepository<Refund, String> {

    List<Refund> findByPaymentIntentIdOrderByCreatedAtDesc(String paymentIntentId);

    List<Refund> findByMerchantIdOrderByCreatedAtDesc(String merchantId);
}
