package com.khaiserulla.invoice.dto;

import com.khaiserulla.invoice.model.Customer;

public record CustomerResponse(Long id, String name, String email) {

    // Converts an entity into a response, so this code isn't repeated everywhere
    //from(...) is a static factory method: a helper that builds a response from an entity. You'll call it like CustomerResponse.from(savedCustomer)
    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(customer.getId(), customer.getName(), customer.getEmail());
    }
}