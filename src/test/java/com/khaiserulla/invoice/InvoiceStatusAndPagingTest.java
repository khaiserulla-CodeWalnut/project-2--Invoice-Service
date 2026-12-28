package com.khaiserulla.invoice;

import com.khaiserulla.invoice.exception.CustomerNotFoundException;
import com.khaiserulla.invoice.model.*;
import com.khaiserulla.invoice.repository.*;
import com.khaiserulla.invoice.service.InvoiceService;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvoiceStatusAndPagingTest {
    private final CustomerRepository customers = mock(CustomerRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceService service = new InvoiceService(invoices, customers);

    // A saved invoice with the given status, returned when the service locks invoice 1
    private Invoice invoiceWithStatus(InvoiceStatus status) {
        var invoice = new Invoice(new Customer("Mira", "mira@example.com"), "Laptop",
                new BigDecimal("100.00"), new BigDecimal("18"), new BigDecimal("18.00"), new BigDecimal("118.00"));
        invoice.setStatus(status);
        when(invoices.findForUpdate(1L)).thenReturn(Optional.of(invoice));
        return invoice;
    }

    // ---------- status changes ----------

    @ParameterizedTest
    @EnumSource(value = InvoiceStatus.class, names = {"PAID", "CANCELLED"})
    void issuedInvoiceCanBePaidOrCancelled(InvoiceStatus target) {
        var invoice = invoiceWithStatus(InvoiceStatus.ISSUED);

        assertEquals(target, service.updateStatus(1L, target).status());
        assertEquals(target, invoice.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = InvoiceStatus.class, names = {"PAID", "CANCELLED"})
    void repeatingTheSameDecisionIsAllowed(InvoiceStatus decision) {
        invoiceWithStatus(decision);

        assertEquals(decision, service.updateStatus(1L, decision).status());
    }

    @Test
    void paidInvoiceCannotBeCancelled() {
        var invoice = invoiceWithStatus(InvoiceStatus.PAID);

        var error = assertThrows(ResponseStatusException.class,
                () -> service.updateStatus(1L, InvoiceStatus.CANCELLED));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(InvoiceStatus.PAID, invoice.getStatus());   // unchanged
    }

    @Test
    void cancelledInvoiceCannotBePaid() {
        var invoice = invoiceWithStatus(InvoiceStatus.CANCELLED);

        var error = assertThrows(ResponseStatusException.class,
                () -> service.updateStatus(1L, InvoiceStatus.PAID));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(InvoiceStatus.CANCELLED, invoice.getStatus());
    }

    @Test
    void unknownInvoiceGives404() {
        when(invoices.findForUpdate(9L)).thenReturn(Optional.empty());
        when(invoices.findById(9L)).thenReturn(Optional.empty());

        var onUpdate = assertThrows(ResponseStatusException.class,
                () -> service.updateStatus(9L, InvoiceStatus.PAID));
        var onLookup = assertThrows(ResponseStatusException.class, () -> service.getInvoice(9L));
        assertEquals(HttpStatus.NOT_FOUND, onUpdate.getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, onLookup.getStatusCode());
    }

    // ---------- listing a customer's invoices ----------

    @ParameterizedTest
    @CsvSource({
        "-1, 10",            // negative page
        "0, 0",              // size too small
        "0, 101",            // size too big
        "2147483647, 2"      // page × size is past the integer limit
    })
    void invalidPagingGives400BeforeTouchingTheDatabase(int page, int size) {
        var error = assertThrows(ResponseStatusException.class, () -> service.listInvoices(7L, page, size));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(customers, invoices);
    }

    @Test
    void unknownCustomerGives404AndDoesNotQueryInvoices() {
        when(customers.existsById(9L)).thenReturn(false);

        assertThrows(CustomerNotFoundException.class, () -> service.listInvoices(9L, 0, 10));
        verifyNoInteractions(invoices);
    }

    @Test
    void listAsksForNewestFirstWithTheRequestedPage() {
        when(customers.existsById(7L)).thenReturn(true);
        when(invoices.findByCustomerId(eq(7L), any())).thenReturn(Page.empty());

        service.listInvoices(7L, 2, 5);

        // Grab the Pageable the service passed to the repository and check it
        ArgumentCaptor<Pageable> paging = ArgumentCaptor.forClass(Pageable.class);
        verify(invoices).findByCustomerId(eq(7L), paging.capture());
        assertEquals(2, paging.getValue().getPageNumber());
        assertEquals(5, paging.getValue().getPageSize());
        assertEquals(Sort.by(Sort.Direction.DESC, "id"), paging.getValue().getSort());
    }
}