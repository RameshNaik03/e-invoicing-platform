package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Demo mode shows every invoice to every visitor. So the app does not start as a demo on a database that holds
 * invoices of anyone else. This runs while the app is being built, before it answers any request.
 */
@Component
public class DemoDatabaseCheck {

    public DemoDatabaseCheck(InvoiceRepository invoices, @Value("${app.demo.enabled:false}") boolean demo) {
        if (!demo) {
            return;
        }
        int others = invoices.countNotUploadedBy(DemoMode.UPLOADER);
        if (others > 0) {
            throw new IllegalStateException("Demo mode cannot use this database: it contains " + others
                    + " invoice(s) that " + DemoMode.UPLOADER + " did not create, and every visitor would see them. "
                    + "Use an empty database or set DEMO_MODE=false.");
        }
    }
}
