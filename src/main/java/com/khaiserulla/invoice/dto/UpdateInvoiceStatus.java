package com.khaiserulla.invoice.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdateInvoiceStatus(
        @NotNull @Pattern(regexp = "PAID|CANCELLED", message = "Choose PAID or CANCELLED") String status) {}
