package com.khaiserulla.invoice.controller;

import com.khaiserulla.invoice.dto.CreateCustomerRequest;
import com.khaiserulla.invoice.dto.CustomerResponse;
import com.khaiserulla.invoice.service.CustomerService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/customers")
public class CustomerController {

    private final CustomerService customerService;

    // Same dependency injection as the service: Spring passes in the CustomerService
    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    // POST /customers  → create a customer → 201
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerResponse createCustomer( @Valid @RequestBody CreateCustomerRequest request) {
        return customerService.createCustomer(request);
    }

    // GET /customers/{id}  → get one customer → 200 (or 404)
    @GetMapping("/{id}")
    public CustomerResponse getCustomer(@PathVariable Long id) {
        return customerService.getCustomer(id);
    }
}