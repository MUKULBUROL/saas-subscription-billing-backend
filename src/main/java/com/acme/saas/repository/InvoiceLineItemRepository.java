package com.acme.saas.repository;

import com.acme.saas.model.InvoiceLineItem;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceLineItemRepository extends JpaRepository<InvoiceLineItem, UUID> {
    List<InvoiceLineItem> findByInvoiceIdOrderByCreatedAtAsc(UUID invoiceId);
}

