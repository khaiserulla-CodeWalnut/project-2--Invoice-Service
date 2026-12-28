package com.khaiserulla.invoice;

import com.khaiserulla.invoice.controller.*;
import com.khaiserulla.invoice.dto.*;
import com.khaiserulla.invoice.exception.*;
import com.khaiserulla.invoice.model.InvoiceStatus;
import com.khaiserulla.invoice.service.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({CustomerController.class, InvoiceController.class})
class OriginalRoutesTest {
    @Autowired MockMvc mvc;
    @MockitoBean CustomerService customers;
    @MockitoBean InvoiceService invoices;

    private static final String CUSTOMER = """
            {"name":"Mira","email":"mira@example.com"}
            """;
    private static final String INVOICE = """
            {"customerId":7,"description":"Laptop","amount":100,"taxRate":18}
            """;
    private final CustomerResponse mira = new CustomerResponse(7L, "Mira", "mira@example.com");

    @Test
    void createCustomer() throws Exception {
        when(customers.createCustomer(new CreateCustomerRequest("Mira", mira.email()))).thenReturn(mira);
        mvc.perform(post("/customers").contentType("application/json").content(CUSTOMER))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.email").value(mira.email()));
    }

    @Test
    void malformedEmail() throws Exception {
        mvc.perform(post("/customers").contentType("application/json")
                .content("{\"name\":\"Mira\",\"email\":\"invalid\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(customers);
    }

    @Test
    void duplicateEmail() throws Exception {
        when(customers.createCustomer(any())).thenThrow(new DuplicateEmailException(mira.email()));
        mvc.perform(post("/customers").contentType("application/json").content(CUSTOMER))
                .andExpect(status().isConflict());
    }

    @Test
    void existingCustomer() throws Exception {
        when(customers.getCustomer(7L)).thenReturn(mira);
        mvc.perform(get("/customers/7")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mira"));
    }

    @Test
    void missingCustomer() throws Exception {
        when(customers.getCustomer(7L)).thenThrow(new CustomerNotFoundException(7L));
        mvc.perform(get("/customers/7")).andExpect(status().isNotFound());
    }

    @Test
    void createInvoice() throws Exception {
        var response = new InvoiceResponse(2L, 7L, "Mira", "Laptop", BigDecimal.valueOf(100),
                BigDecimal.valueOf(18), BigDecimal.valueOf(18), BigDecimal.valueOf(118),
                InvoiceStatus.ISSUED, LocalDate.of(2026, 12, 27));
        when(invoices.createInvoice(any())).thenReturn(response);
        mvc.perform(post("/invoices").contentType("application/json").content(INVOICE))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.customerId").value(7))
                .andExpect(jsonPath("$.totalAmount").value(118))
                .andExpect(jsonPath("$.status").value("ISSUED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0,18", "-1,18", "1.001,18", "10,-1", "10,101"})
    void invalidMoneyOrRate(String pair) throws Exception {
        String[] parts = pair.split(",");
        String body = INVOICE.replace("100", parts[0]).replace(":18}", ":" + parts[1] + "}");
        mvc.perform(post("/invoices").contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(invoices);
    }

    @Test
    void invoiceForMissingCustomer() throws Exception {
        when(invoices.createInvoice(any())).thenThrow(new CustomerNotFoundException(7L));
        mvc.perform(post("/invoices").contentType("application/json").content(INVOICE))
                .andExpect(status().isNotFound());
    }
}
