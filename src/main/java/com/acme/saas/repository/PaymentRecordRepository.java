package com.acme.saas.repository;

import com.acme.saas.model.PaymentRecord;
import com.acme.saas.model.PaymentStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRecordRepository extends JpaRepository<PaymentRecord, UUID> {
    List<PaymentRecord> findByInvoiceIdOrderByCreatedAtDesc(UUID invoiceId);

    Page<PaymentRecord> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId, Pageable pageable);

    Optional<PaymentRecord> findByIdempotencyKey(String idempotencyKey);

    Optional<PaymentRecord> findByProviderRef(String providerRef);

    int countByInvoiceId(UUID invoiceId);

    @Query("SELECT p FROM PaymentRecord p JOIN FETCH p.invoice "
            + "WHERE p.status IN :statuses AND p.nextRetryAt < :cutoff")
    List<PaymentRecord> findByStatusInAndNextRetryAtBefore(
            @Param("statuses") Collection<PaymentStatus> statuses,
            @Param("cutoff") Instant cutoff);
}
