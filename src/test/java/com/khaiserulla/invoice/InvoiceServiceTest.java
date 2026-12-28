package com.khaiserulla.invoice;

import com.khaiserulla.invoice.dto.CreateInvoiceRequest;
import com.khaiserulla.invoice.exception.CustomerNotFoundException;
import com.khaiserulla.invoice.model.*;
import com.khaiserulla.invoice.repository.*;
import com.khaiserulla.invoice.service.InvoiceService;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.AdditionalAnswers;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvoiceServiceTest {
    private final CustomerRepository customers = mock(CustomerRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceService service = new InvoiceService(invoices, customers);

    @ParameterizedTest
    @CsvSource({
        "999.99, 18, 180.00, 1179.99",
        "0.05, 10, 0.01, 0.06",
        "0.04, 10, 0.00, 0.04",
        "12.34, 0, 0.00, 12.34",
        "12.34, 100, 12.34, 24.68"
    })
    void roundsTaxBeforeAddingIt(BigDecimal amount, BigDecimal rate, BigDecimal tax, BigDecimal total) {
        Customer customer = new Customer("Mira", "mira@example.com");
        when(customers.findById(1L)).thenReturn(Optional.of(customer));
        when(invoices.save(any(Invoice.class))).thenAnswer(AdditionalAnswers.returnsFirstArg());

        var result = service.createInvoice(new CreateInvoiceRequest(1L, "Order", amount, rate));
        assertEquals(tax, result.taxAmount());
        assertEquals(total, result.totalAmount());
        assertEquals(InvoiceStatus.ISSUED, result.status());
        assertEquals("Mira", result.customerName());
        verify(invoices).save(any(Invoice.class));
    }

    @Test
    void unknownCustomerDoesNotCreateInvoice() {
        when(customers.findById(9L)).thenReturn(Optional.empty());
        var request = new CreateInvoiceRequest(9L, "Order", BigDecimal.TEN, BigDecimal.ZERO);
        assertThrows(CustomerNotFoundException.class, () -> service.createInvoice(request));
        verifyNoInteractions(invoices);
    }
}
