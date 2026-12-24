package dev.rameshnaik.einvoice;

import dev.rameshnaik.einvoice.parser.XRechnungUblParser;
import dev.rameshnaik.einvoice.validation.InvoiceValidator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Connects the plain Java invoice engine to Spring. The engine itself knows nothing about Spring. */
@Configuration
public class EngineConfig {

    @Bean
    public XRechnungUblParser invoiceParser() {
        return new XRechnungUblParser();
    }

    @Bean
    public InvoiceValidator invoiceValidator() {
        return InvoiceValidator.withDefaultRules();
    }
}
