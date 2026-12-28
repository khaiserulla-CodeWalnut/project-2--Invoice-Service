package com.khaiserulla.invoice;

import com.khaiserulla.invoice.model.InvoiceStatus;
import com.khaiserulla.invoice.repository.InvoiceRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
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
class InvoiceStatusRaceTest {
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
    void simultaneousPaidAndCancelledLetOnlyOneDecisionWin() throws Exception {
        long invoiceId = createInvoice();
        List<String> decisions = List.of("PAID", "PAID", "CANCELLED", "CANCELLED");

        List<Callable<ResultActions>> calls = new ArrayList<>();
        for (String decision : decisions) {
            calls.add(() -> mvc.perform(patch("/invoices/{id}/status", invoiceId)
                    .contentType("application/json")
                    .content("{\"status\":\"" + decision + "\"}")));
        }
        List<Integer> statuses = atTheSameTime(calls);

        // Whatever got saved is the winner: its requests get 200, the other decision's get 409
        InvoiceStatus stored = invoices.findById(invoiceId).orElseThrow().getStatus();
        // Without this, an invoice stuck at ISSUED would expect four 409s and still pass
        assertTrue(stored == InvoiceStatus.PAID || stored == InvoiceStatus.CANCELLED,
                "Expected a winner, got " + stored);
        List<Integer> expected = new ArrayList<>();
        for (String decision : decisions) {
            expected.add(decision.equals(stored.name()) ? 200 : 409);
        }
        assertEquals(expected, statuses, "stored " + stored + ", statuses were " + statuses);
    }

    // ---------- helpers ----------

    private long createInvoice() throws Exception {
        String customer = mvc.perform(post("/customers").contentType("application/json")
                        .content("{\"name\":\"Mira\",\"email\":\"race@example.com\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long customerId = json.readTree(customer).get("id").asLong();

        String invoice = mvc.perform(post("/invoices").contentType("application/json").content("""
                        {"customerId":%d,"description":"Laptop","amount":100,"taxRate":18}
                        """.formatted(customerId)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(invoice).get("id").asLong();
    }

    // Fires all the calls at the same moment, and returns each one's HTTP status code
    private List<Integer> atTheSameTime(List<Callable<ResultActions>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch startingLine = new CountDownLatch(1);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (Callable<ResultActions> call : calls) {
                results.add(pool.submit(() -> {
                    startingLine.await();
                    return call.call().andReturn().getResponse().getStatus();
                }));
            }
            startingLine.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }
}