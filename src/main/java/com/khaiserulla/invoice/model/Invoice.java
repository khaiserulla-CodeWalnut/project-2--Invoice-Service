package com.khaiserulla.invoice.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "invoices")
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)              // every invoice must have a customer
    @JoinColumn(name = "customer_id")         // the foreign key column name
    private Customer customer;

    @Column(nullable = false)
    private String description;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;                // before tax, e.g. 1000.00

    @Column(nullable = false, precision = 5, scale = 2)
    private BigDecimal taxRate;               // percent, e.g. 18.00

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal taxAmount;             // e.g. 180.00

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;           // e.g. 1180.00

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InvoiceStatus status;

    @Column(nullable = false)
    private LocalDate issueDate;

     // TODO 1: protected empty constructor (same as Customer)
    protected Invoice() {
    }

    public Invoice(Customer customer, String description, BigDecimal amount, BigDecimal taxRate, BigDecimal taxAmount, BigDecimal totalAmount) {
        this.customer = customer;
        this.description = description;
        this.amount = amount;
        this.taxRate = taxRate;
        this.taxAmount = taxAmount;
        this.totalAmount = totalAmount;
        this.status = InvoiceStatus.ISSUED;
        this.issueDate = LocalDate.now();
    }

    public Long getId() {
        return id;
    }

    public Customer getCustomer() {
        return customer;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getTaxRate() {
        return taxRate;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public InvoiceStatus getStatus() {
        return status;
    }

    public LocalDate getIssueDate() {
        return issueDate;
    }

    public void setStatus(InvoiceStatus status) {    
        this.status = status;
    }


}