package com.acme.saas.repository;

import com.acme.saas.model.Invoice;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {
    List<Invoice> findByOrganizationIdOrderByIssuedAtDesc(UUID organizationId);
}
