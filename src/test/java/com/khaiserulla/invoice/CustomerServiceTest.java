package com.khaiserulla.invoice;

import com.khaiserulla.invoice.dto.*;
import com.khaiserulla.invoice.exception.*;
import com.khaiserulla.invoice.model.Customer;
import com.khaiserulla.invoice.repository.CustomerRepository;
import com.khaiserulla.invoice.service.CustomerService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerServiceTest {
    private final CustomerRepository customers = mock(CustomerRepository.class);
    private final CustomerService service = new CustomerService(customers);
    private final CreateCustomerRequest request = new CreateCustomerRequest("Mira", "mira@example.com");

    @Test
    void returnsDatabaseAssignedIdAndSubmittedFields() {
        when(customers.save(any(Customer.class))).thenAnswer(call -> {
            Customer saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 42L);
            return saved;
        });
        assertEquals(new CustomerResponse(42L, request.name(), request.email()),
                service.createCustomer(request));
    }

    @Test
    void duplicateEmailDoesNotInsert() {
        when(customers.existsByEmail(request.email())).thenReturn(true);
        assertThrows(DuplicateEmailException.class, () -> service.createCustomer(request));
        verify(customers, never()).save(any());
    }

    @Test
    void returnsCustomerById() {
        Customer customer = new Customer(request.name(), request.email());
        ReflectionTestUtils.setField(customer, "id", 42L);
        when(customers.findById(42L)).thenReturn(Optional.of(customer));
        assertEquals(new CustomerResponse(42L, request.name(), request.email()), service.getCustomer(42L));
    }

    @Test
    void missingIdThrows() {
        when(customers.findById(7L)).thenReturn(Optional.empty());
        assertThrows(CustomerNotFoundException.class, () -> service.getCustomer(7L));
    }
}
