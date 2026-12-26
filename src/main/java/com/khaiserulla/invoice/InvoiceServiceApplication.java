package com.khaiserulla.invoice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import java.util.TimeZone;

@SpringBootApplication
public class InvoiceServiceApplication {

    public static void main(String[] args) {
        // Java on Windows reports the old name "Asia/Calcutta", which PostgreSQL 17 rejects
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
        SpringApplication.run(InvoiceServiceApplication.class, args);
    }
}
