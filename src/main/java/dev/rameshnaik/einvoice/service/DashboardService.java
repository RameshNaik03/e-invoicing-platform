package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.domain.Actor;
import dev.rameshnaik.einvoice.domain.AuditEvent;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import dev.rameshnaik.einvoice.persistence.AuditLog;
import dev.rameshnaik.einvoice.persistence.CompanyRepository;
import dev.rameshnaik.einvoice.persistence.DashboardRepository;
import dev.rameshnaik.einvoice.persistence.InvoiceRepository;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class DashboardService {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final int RECENT_LIMIT = 5;
    private static final int URGENT_LIMIT = 20;

    private final DashboardRepository dashboards;
    private final CompanyRepository companies;
    private final InvoiceRepository invoices;
    private final AuditLog auditLog;

    public DashboardService(DashboardRepository dashboards, CompanyRepository companies, InvoiceRepository invoices,
                           AuditLog auditLog) {
        this.dashboards = dashboards;
        this.companies = companies;
        this.invoices = invoices;
        this.auditLog = auditLog;
    }

    public DashboardData get(Actor actor, int days, boolean admin, boolean approver) {
        if (days != 7 && days != 30 && days != 90) {
            throw new IllegalArgumentException("days must be 7, 30, or 90");
        }

        LocalDate today = LocalDate.now(BERLIN);
        LocalDate currentStart = today.minusDays(days - 1L);
        Instant start = currentStart.atStartOfDay(BERLIN).toInstant();
        Instant end = today.plusDays(1).atStartOfDay(BERLIN).toInstant();
        Instant previousStart = currentStart.minusDays(days).atStartOfDay(BERLIN).toInstant();

        Map<InvoiceStatus, Long> current = dashboards.totalsByStatus(actor.companyId(), start, end);
        Map<InvoiceStatus, Long> previous = dashboards.totalsByStatus(actor.companyId(), previousStart, start);
        Map<LocalDate, Map<InvoiceStatus, Long>> daily = dashboards.dailyTotals(actor.companyId(), start, end);
        DashboardRepository.ProblemTotals problems = dashboards.problemTotals(actor.companyId(), start, end);

        List<DailyTotals> daysWithTotals = java.util.stream.IntStream.range(0, days)
                .mapToObj(offset -> currentStart.plusDays(offset))
                .map(date -> new DailyTotals(date, statusTotals(daily.getOrDefault(date, Map.of()))))
                .toList();
        List<AuditEvent> activity = admin ? auditLog.latest(actor.companyId(), RECENT_LIMIT) : List.of();
        return new DashboardData(companies.name(actor.companyId()), days, sum(current), sum(previous),
                statusTotals(current), statusTotals(previous), daysWithTotals, problems.withProblems(),
                problems.withoutProblems(), dashboards.waitingForApproval(actor.companyId()),
                invoices.findRecent(actor.companyId(), RECENT_LIMIT), activity,
                approver ? dashboards.waitingFor(actor) : 0, invoices.findMostUrgent(actor, approver, URGENT_LIMIT),
                invoices.findLastDecided(actor.companyId(), RECENT_LIMIT));
    }

    private static long sum(Map<InvoiceStatus, Long> values) {
        return values.values().stream().mapToLong(count -> count).sum();
    }

    private static List<StatusTotal> statusTotals(Map<InvoiceStatus, Long> values) {
        return java.util.Arrays.stream(InvoiceStatus.values())
                .map(status -> new StatusTotal(status, values.getOrDefault(status, 0L)))
                .toList();
    }

    /**
     * waitingForApproval counts every open invoice of the company; waitingForYou only those this user may decide, so it
     * is 0 without the APPROVER role. openInvoices are the most urgent ones: for an approver those they may decide, for
     * everyone else those of the company.
     */
    public record DashboardData(String companyName, int days, long invoiceCount, long previousInvoiceCount,
                                List<StatusTotal> totalsByStatus, List<StatusTotal> previousTotalsByStatus,
                                List<DailyTotals> invoicesPerDay, long invoicesWithProblems,
                                long invoicesWithoutProblems, long waitingForApproval,
                                List<StoredInvoice> recentInvoices, List<AuditEvent> recentActivity,
                                long waitingForYou, List<StoredInvoice> openInvoices,
                                List<StoredInvoice> lastDecisions) {
    }

    public record StatusTotal(InvoiceStatus status, long count) {
    }

    public record DailyTotals(LocalDate date, List<StatusTotal> byStatus) {
    }
}
