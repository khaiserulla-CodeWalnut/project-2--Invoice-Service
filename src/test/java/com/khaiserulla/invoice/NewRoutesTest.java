package com.khaiserulla.invoice;

import com.khaiserulla.invoice.controller.*;
import com.khaiserulla.invoice.dto.*;
import com.khaiserulla.invoice.exception.CustomerNotFoundException;
import com.khaiserulla.invoice.model.InvoiceStatus;
import com.khaiserulla.invoice.service.InvoiceService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({InvoiceController.class, CustomerInvoiceController.class})
class NewRoutesTest {
    @Autowired MockMvc mvc;
    @MockitoBean InvoiceService invoices;

    private InvoiceResponse invoice(long id, InvoiceStatus status) {
        return new InvoiceResponse(id, 7L, "Mira", "Laptop", new BigDecimal("100.00"), new BigDecimal("18"),
                new BigDecimal("18.00"), new BigDecimal("118.00"), status, LocalDate.of(2026, 12, 28));
    }

    // ---------- GET /invoices/{id} ----------

    @Test
    void getInvoiceReturnsItsDetails() throws Exception {
        when(invoices.getInvoice(1L)).thenReturn(invoice(1L, InvoiceStatus.ISSUED));

        mvc.perform(get("/invoices/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.customerName").value("Mira"))
                .andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.issueDate").value("2026-12-28"));
    }

    @Test
    void unknownInvoiceGives404WithAMessage() throws Exception {
        when(invoices.getInvoice(99L))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found with id 99"));

        mvc.perform(get("/invoices/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Invoice not found with id 99"));
    }

    // ---------- GET /customers/{customerId}/invoices ----------

    @Test
    void listWithoutParamsUsesPage0Size10() throws Exception {
        when(invoices.listInvoices(7L, 0, 10)).thenReturn(new InvoicePage(List.of(), 0, 10, 0, 0));

        mvc.perform(get("/customers/7/invoices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());
        verify(invoices).listInvoices(7L, 0, 10);
    }

    @Test
    void listReturnsThePageAndItsTotals() throws Exception {
        when(invoices.listInvoices(7L, 1, 1))
                .thenReturn(new InvoicePage(List.of(invoice(3L, InvoiceStatus.ISSUED)), 1, 1, 2, 2));

        mvc.perform(get("/customers/7/invoices").param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(3))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void nonNumericPageGives400WithoutCallingTheService() throws Exception {
        mvc.perform(get("/customers/7/invoices").param("page", "abc"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(invoices);
    }

    @Test
    void listForUnknownCustomerGives404() throws Exception {
        when(invoices.listInvoices(99L, 0, 10)).thenThrow(new CustomerNotFoundException(99L));

        mvc.perform(get("/customers/99/invoices"))
                .andExpect(status().isNotFound());
    }

    // ---------- PATCH /invoices/{id}/status ----------

    @Test
    void markingPaidReturnsTheUpdatedInvoice() throws Exception {
        when(invoices.updateStatus(1L, InvoiceStatus.PAID)).thenReturn(invoice(1L, InvoiceStatus.PAID));

        mvc.perform(patch("/invoices/1/status").contentType("application/json")
                        .content("{\"status\":\"PAID\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
        verify(invoices).updateStatus(1L, InvoiceStatus.PAID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HELLO", "ISSUED", "paid", ""})
    void anythingOtherThanPaidOrCancelledGives400(String value) throws Exception {
        mvc.perform(patch("/invoices/1/status").contentType("application/json")
                        .content("{\"status\":\"" + value + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.status").value("Choose PAID or CANCELLED"));
        verifyNoInteractions(invoices);
    }

    @Test
    void missingStatusGives400() throws Exception {
        mvc.perform(patch("/invoices/1/status").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.status").exists());
        verifyNoInteractions(invoices);
    }

    @Test
    void switchingAFinalDecisionGives409() throws Exception {
        when(invoices.updateStatus(1L, InvoiceStatus.CANCELLED))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Invoice is already PAID"));

        mvc.perform(patch("/invoices/1/status").contentType("application/json")
                        .content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Invoice is already PAID"));
    }
}