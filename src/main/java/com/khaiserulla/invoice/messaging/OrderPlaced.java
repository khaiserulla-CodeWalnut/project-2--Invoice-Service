package com.khaiserulla.invoice.messaging;

import com.khaiserulla.invoice.dto.CreateInvoiceRequest;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record OrderPlaced(
        @NotNull UUID eventId,
        @NotNull @Pattern(regexp = "OrderPlaced") String eventType,
        @NotNull @Min(1) @Max(1) Integer version,
        @NotNull Instant occurredAt,
        @NotNull @Positive Long orderId,
        @NotNull @Positive Long customerId,
        @NotBlank @Size(max = 255) String description,
        @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal taxRate) {

    CreateInvoiceRequest invoiceRequest() {
        return new CreateInvoiceRequest(customerId, description, amount, taxRate);
    }
}
