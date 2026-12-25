package dev.rameshnaik.einvoice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class EInvoicingApplication {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(EInvoicingApplication.class);
        // Cloud platforms such as Render give the database as one DATABASE_URL (postgresql://user:pw@host/db).
        // It only fills DB_URL, DB_USER and DB_PASSWORD when those are not set themselves.
        app.setDefaultProperties(DatabaseUrl.toProperties(System.getenv("DATABASE_URL")));
        app.run(args);
    }
}
