package dev.rameshnaik.einvoice;

import dev.rameshnaik.einvoice.ai.FakeAssistant;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * Starts the app with the fake AI against the test schema, to click through the AI screens without a key and
 * without cost. Test code only: it is never part of the jar. Log in with the test users from ApiClient.
 */
public final class RunWithFakeAi {

    private RunWithFakeAi() {
    }

    public static void main(String[] args) {
        new SpringApplicationBuilder(EInvoicingApplication.class)
                .initializers(context -> context.getBeanFactory().registerSingleton("fakeAssistant", new FakeAssistant()))
                .run("--spring.datasource.hikari.schema=integration_test", "--spring.flyway.default-schema=integration_test");
    }
}
