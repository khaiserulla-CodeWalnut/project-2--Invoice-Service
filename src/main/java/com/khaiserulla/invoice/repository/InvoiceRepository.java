package com.khaiserulla.invoice.repository;

import com.khaiserulla.invoice.model.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;

//What do Invoice and Long tell Spring?

//Invoice: which entity (which table) this repository works with
//Long: the type of its ID field, so findById takes a Long
public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
}