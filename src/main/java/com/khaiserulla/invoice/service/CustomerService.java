package com.khaiserulla.invoice.service;

import com.khaiserulla.invoice.dto.CreateCustomerRequest;
import com.khaiserulla.invoice.dto.CustomerResponse;
import com.khaiserulla.invoice.exception.CustomerNotFoundException;
import com.khaiserulla.invoice.exception.DuplicateEmailException;
import com.khaiserulla.invoice.model.Customer;
import com.khaiserulla.invoice.repository.CustomerRepository;
import org.springframework.stereotype.Service;

@Service   // Spring creates one CustomerService at startup
public class CustomerService {

    private final CustomerRepository customerRepository;

    // Spring sees this constructor and passes in the CustomerRepository it created
    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    public CustomerResponse createCustomer(CreateCustomerRequest request) {
        if (customerRepository.existsByEmail(request.email())) {
            throw new DuplicateEmailException(request.email());
        }
        Customer customer = new Customer(request.name(), request.email());   // DTO → entity
        Customer saved = customerRepository.save(customer);                   // INSERT, ID assigned
        return CustomerResponse.from(saved);                                  // entity → DTO
    }

    public CustomerResponse getCustomer(Long id) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new CustomerNotFoundException(id));
        return CustomerResponse.from(customer);
    }
}