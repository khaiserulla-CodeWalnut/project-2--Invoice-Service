package com.khaiserulla.invoice;

import com.khaiserulla.invoice.repository.InvoiceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class InvoiceServiceApplicationTests {
    @Container
    static final PostgreSQLContainer db = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", db::getJdbcUrl);
        properties.add("spring.datasource.username", db::getUsername);
        properties.add("spring.datasource.password", db::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired InvoiceRepository invoices;

    @Test
    void customerAndInvoicePersistInPostgres() throws Exception {
        var customer = mvc.perform(post("/customers").contentType("application/json")
                        .content("{\"name\":\"Mira\",\"email\":\"mira@example.com\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        long customerId = json.readTree(customer.getContentAsString()).get("id").asLong();
        mvc.perform(get("/customers/{id}", customerId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("mira@example.com"));

        var invoice = mvc.perform(post("/invoices").contentType("application/json").content("""
                {"customerId":%d,"description":"Laptop","amount":999.99,"taxRate":18}
                """.formatted(customerId)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.taxAmount").value(180.0))
                .andExpect(jsonPath("$.totalAmount").value(1179.99)).andReturn().getResponse();
        long invoiceId = json.readTree(invoice.getContentAsString()).get("id").asLong();
        var saved = invoices.findById(invoiceId).orElseThrow();
        assertEquals(customerId, saved.getCustomer().getId());
        assertEquals("1179.99", saved.getTotalAmount().toPlainString());
    }
}
