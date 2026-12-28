package dev.rameshnaik.einvoice.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The problems of one invoice: how many there are, and the details of at most {@value #MAX_LISTED} of them. An invoice
 * with thousands of lines can have thousands of problems. It is still accepted, but the invoice list loads the details of
 * 100 invoices at once, so keeping all of them could use up the server's memory.
 */
public record FindingReport(List<Finding> listed, int total) {

    public static final int MAX_LISTED = 200;

    public FindingReport {
        listed = List.copyOf(listed);
    }

    /**
     * Keeps the first findings, but at least one of each code. The screens show a check as passed when it has no finding,
     * so leaving out the only VAT problem behind 200 wrong lines would be a false "passed".
     */
    public static FindingReport of(List<Finding> all) {
        if (all.size() <= MAX_LISTED) {
            return new FindingReport(all, all.size());
        }
        Set<String> missingCodes = new HashSet<>();
        all.forEach(finding -> missingCodes.add(finding.code()));
        List<Finding> listed = new ArrayList<>();
        for (Finding finding : all) {
            boolean firstOfItsCode = missingCodes.remove(finding.code());
            if (firstOfItsCode || listed.size() + missingCodes.size() < MAX_LISTED) {
                listed.add(finding);
            }
        }
        return new FindingReport(listed, all.size());
    }

    public boolean truncated() {
        return total > listed.size();
    }
}
