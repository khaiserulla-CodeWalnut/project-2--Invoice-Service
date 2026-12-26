package com.khaiserulla.invoice.dto;

import com.khaiserulla.invoice.model.Invoice;
import com.khaiserulla.invoice.model.InvoiceStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

public record InvoiceResponse(
        Long id,
        Long customerId,
        String customerName,
        String description,
        BigDecimal amount,
        BigDecimal taxRate,
        BigDecimal taxAmount,
        BigDecimal totalAmount,
        InvoiceStatus status,
        LocalDate issueDate) {

       public static InvoiceResponse from(Invoice invoice) {
        return new InvoiceResponse(
                invoice.getId(),
                invoice.getCustomer().getId(),
                invoice.getCustomer().getName(),
                invoice.getDescription(),
                invoice.getAmount(),
                invoice.getTaxRate(),
                invoice.getTaxAmount(),
                invoice.getTotalAmount(),
                invoice.getStatus(),
                invoice.getIssueDate()
        );
    }
}