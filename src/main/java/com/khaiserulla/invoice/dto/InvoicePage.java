package com.khaiserulla.invoice.dto;

import java.util.List;
import org.springframework.data.domain.Page;

public record InvoicePage(List<InvoiceResponse> content, int page, int size,
                          long totalElements, int totalPages) {
    public static InvoicePage from(Page<InvoiceResponse> result) {
        return new InvoicePage(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }
}
