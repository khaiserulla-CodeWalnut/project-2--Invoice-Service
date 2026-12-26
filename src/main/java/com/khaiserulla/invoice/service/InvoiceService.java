package com.khaiserulla.invoice.service;
import com.khaiserulla.invoice.dto.CreateInvoiceRequest;
import com.khaiserulla.invoice.dto.InvoiceResponse;
import java.math.BigDecimal;
import java.math.RoundingMode; 
import com.khaiserulla.invoice.exception.CustomerNotFoundException;
import com.khaiserulla.invoice.model.Invoice;
import com.khaiserulla.invoice.repository.InvoiceRepository;
import com.khaiserulla.invoice.repository.CustomerRepository;
import org.springframework.stereotype.Service;
// imports: work them out from what you use (VS Code will suggest them)

@Service
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final CustomerRepository customerRepository;


    public InvoiceService(InvoiceRepository invoiceRepository, CustomerRepository customerRepository) {
        this.invoiceRepository = invoiceRepository;
        this.customerRepository = customerRepository;
    }

    public InvoiceResponse createInvoice(CreateInvoiceRequest request) {
        // 1. Find the customer by request.customerId(), or throw CustomerNotFoundException
        var customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new CustomerNotFoundException(request.customerId()));

        // 2. taxAmount = amount × taxRate ÷ 100, rounded to 2 decimals (HALF_UP)
        var taxAmount = request.amount().multiply(request.taxRate()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        
        // 3. totalAmount = amount + taxAmount
        var totalAmount = request.amount().add(taxAmount);
        
        // 4. Create a new Invoice with the 6-argument constructor, then save it
        var invoice = new Invoice(customer, request.description(), request.amount(),
                          request.taxRate(), taxAmount, totalAmount);

        // 5. Return InvoiceResponse.from(saved)
        var saved = invoiceRepository.save(invoice);
        return InvoiceResponse.from(saved);
    }
}