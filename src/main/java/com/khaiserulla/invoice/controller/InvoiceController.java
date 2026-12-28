package com.khaiserulla.invoice.controller;

import com.khaiserulla.invoice.dto.CreateInvoiceRequest;
import com.khaiserulla.invoice.dto.InvoiceResponse;
import com.khaiserulla.invoice.dto.UpdateInvoiceStatus;
import com.khaiserulla.invoice.model.InvoiceStatus;
import com.khaiserulla.invoice.service.InvoiceService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/invoices")
public class InvoiceController {

    private final InvoiceService invoiceService;

    // Same dependency injection as the service: Spring passes in the InvoiceService
    public InvoiceController(InvoiceService invoiceService) {
        this.invoiceService = invoiceService;
    }

    // POST /invoices  → create an invoice → 201
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public InvoiceResponse createInvoice(@Valid @RequestBody CreateInvoiceRequest request) {
        return invoiceService.createInvoice(request);
    }

    @GetMapping("/{id}")
    public InvoiceResponse getInvoice(@PathVariable Long id) {
        return invoiceService.getInvoice(id);
    }

    @PatchMapping("/{id}/status")
    public InvoiceResponse updateStatus(@PathVariable Long id, @Valid @RequestBody UpdateInvoiceStatus request) {
        return invoiceService.updateStatus(id, InvoiceStatus.valueOf(request.status()));
    }
}
