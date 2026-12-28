package com.khaiserulla.invoice.controller;

import com.khaiserulla.invoice.dto.InvoicePage;
import com.khaiserulla.invoice.service.InvoiceService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/customers/{customerId}/invoices")
public class CustomerInvoiceController {
    private final InvoiceService invoices;

    public CustomerInvoiceController(InvoiceService invoices) {
        this.invoices = invoices;
    }

    @GetMapping
    public InvoicePage list(@PathVariable Long customerId,
                            @RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "10") int size) {
        return invoices.listInvoices(customerId, page, size);
    }
}
