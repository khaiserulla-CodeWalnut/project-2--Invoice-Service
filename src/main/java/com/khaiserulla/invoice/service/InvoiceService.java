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
import com.khaiserulla.invoice.dto.InvoicePage;
import com.khaiserulla.invoice.model.InvoiceStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;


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

    public InvoiceResponse getInvoice(Long id) {
        return InvoiceResponse.from(invoiceRepository.findById(id)
                .orElseThrow(() -> missingInvoice(id)));
    }

    public InvoicePage listInvoices(Long customerId, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Use a non-negative page, size 1 to 100 and an offset within integer range");
        }
        if (!customerRepository.existsById(customerId)) {
            throw new CustomerNotFoundException(customerId);
        }
        var paging = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        return InvoicePage.from(invoiceRepository.findByCustomerId(customerId, paging)
                .map(InvoiceResponse::from));
    }

    @Transactional
    public InvoiceResponse updateStatus(Long id, InvoiceStatus target) {
        // Serialize competing decisions. JPA writes the changed entity at commit.
        var invoice = invoiceRepository.findForUpdate(id).orElseThrow(() -> missingInvoice(id));
        if (target != InvoiceStatus.PAID && target != InvoiceStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose PAID or CANCELLED");
        }
        if (invoice.getStatus() != InvoiceStatus.ISSUED && invoice.getStatus() != target) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Invoice is already " + invoice.getStatus());
        }
        invoice.setStatus(target);
        return InvoiceResponse.from(invoice);
    }

    private ResponseStatusException missingInvoice(Long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found with id " + id);
    }
}
