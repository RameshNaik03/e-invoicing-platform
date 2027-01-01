package dev.rameshnaik.einvoice.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FindingReportTest {

    @Test
    void keepsEverythingUpToTheLimit() {
        List<Finding> all = lines(FindingReport.MAX_LISTED);
        FindingReport report = FindingReport.of(all);
        assertEquals(all, report.listed());
        assertEquals(200, report.total());
        assertFalse(report.truncated());
    }

    @Test
    void keepsTheFirstOnesAndTheRealTotal() {
        List<Finding> all = lines(201);
        FindingReport report = FindingReport.of(all);
        assertEquals(all.subList(0, 200), report.listed());
        assertEquals(201, report.total());
        assertTrue(report.truncated());
    }

    /** Otherwise the screens would show the VAT and duplicate checks as passed. */
    @Test
    void keepsAtLeastOneOfEveryCodeInTheOriginalOrder() {
        List<Finding> all = lines(5000);
        all.add(Finding.error("BR-CO-17", "first"));
        all.add(Finding.error("BR-CO-17", "second"));
        all.add(Finding.error("DUP-01", "duplicate"));
        FindingReport report = FindingReport.of(all);
        assertEquals(200, report.listed().size());
        assertEquals(5003, report.total());
        assertEquals(all.subList(0, 198), report.listed().subList(0, 198));
        assertEquals(List.of("first", "duplicate"), report.listed().subList(198, 200).stream().map(finding -> finding.message()).toList());
    }

    private static List<Finding> lines(int count) {
        List<Finding> all = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            all.add(Finding.error("LINE-01", "Line " + i));
        }
        return all;
    }
}
