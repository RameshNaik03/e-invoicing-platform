import type { DashboardData, DemoInfo, Draft, Finding, Invoice, InvoiceData, Me } from './types';

/** What the fake AI in the backend tests "reads" from the plain sample PDF. */
export function invoiceData(overrides: Partial<InvoiceData> = {}): InvoiceData {
  return {
    number: 'RE-2026-003',
    issueDate: '2026-12-10',
    dueDate: '2027-01-09',
    paymentTerms: 'Payable within 30 days.',
    currency: 'EUR',
    buyerReference: 'PO-4711',
    sellerName: 'Muster Büro GmbH',
    sellerTaxId: 'DE00000000I',
    buyerName: 'Beispiel Kunde AG',
    lines: [
      { id: '1', itemName: 'Desk lamp', quantity: '2', unitPrice: '45.00', netAmount: '90.00' },
      { id: '2', itemName: 'Paper, 5 boxes', quantity: '1', unitPrice: '30.00', netAmount: '30.00' },
    ],
    vatBreakdown: [{ category: 'S', rate: '19', taxableAmount: '120.00', taxAmount: '22.80' }],
    totals: {
      lineTotal: '120.00',
      allowances: '',
      charges: '',
      net: '120.00',
      vat: '22.80',
      gross: '142.80',
      prepaid: '',
      amountDue: '142.80',
    },
    notes: 'The last character of the seller VAT ID is hard to read.',
    ...overrides,
  };
}

export function draft(overrides: Partial<Draft> = {}): Draft {
  return {
    id: '99999999-8888-7777-6666-555555555555',
    status: 'OPEN',
    extracted: invoiceData(),
    model: 'claude-opus-5-6',
    createdBy: 'anna',
    createdAt: '2026-12-25T10:00:00Z',
    closedAt: null,
    invoiceId: null,
    ...overrides,
  };
}

/** An invoice like the one the server returns for samples/valid.xml. */
export function invoice(overrides: Partial<Invoice> = {}): Invoice {
  return {
    id: '11111111-2222-3333-4444-555555555555',
    number: 'RE-2026-001',
    sellerName: 'Muster Büro GmbH',
    buyerName: 'Beispiel Kunde AG',
    issueDate: '2026-12-01',
    dueDate: '2026-12-31',
    currency: 'EUR',
    netTotal: 1000,
    vatTotal: 190,
    grossTotal: 1190,
    status: 'READY_FOR_APPROVAL',
    uploadedAt: '2026-12-25T10:00:00Z',
    findings: [],
    problemCount: overrides.findings?.length ?? 0,
    uploadedBy: 'anna',
    decidedBy: null,
    decidedAt: null,
    decisionComment: null,
    source: 'XML',
    invoiceFormat: 'XRECHNUNG',
    ...overrides,
  };
}

export const approver: Me = { username: 'ben', roles: ['APPROVER'], companyName: 'Example Company' };
export const uploader: Me = { username: 'anna', roles: ['UPLOADER'], companyName: 'Example Company' };

export function dashboard(overrides: Partial<DashboardData> = {}): DashboardData {
  return {
    companyName: 'Example Company',
    days: 7,
    invoiceCount: 0,
    previousInvoiceCount: 0,
    totalsByStatus: [
      { status: 'READY_FOR_APPROVAL', count: 0 },
      { status: 'NEEDS_REVIEW', count: 0 },
      { status: 'APPROVED', count: 0 },
      { status: 'REJECTED', count: 0 },
    ],
    previousTotalsByStatus: [
      { status: 'READY_FOR_APPROVAL', count: 0 },
      { status: 'NEEDS_REVIEW', count: 0 },
      { status: 'APPROVED', count: 0 },
      { status: 'REJECTED', count: 0 },
    ],
    invoicesPerDay: [],
    invoicesWithProblems: 0,
    invoicesWithoutProblems: 0,
    waitingForApproval: 0,
    recentInvoices: [],
    recentActivity: [],
    waitingForYou: 0,
    openInvoices: [],
    lastDecisions: [],
    ...overrides,
  };
}

/** A finding as the server sends it. Without amounts, like most of them. */
export function finding(code: string, overrides: Partial<Finding> = {}): Finding {
  return { code, severity: 'ERROR', message: `Message of ${code}.`, expected: null, actual: null, ...overrides };
}

/** What a demo server answers on GET /api/demo. */
export const DEMO: DemoInfo = {
  demo: true,
  users: { 'demo-uploader': 'creates sample invoices', 'demo-approver': 'approves or rejects them' },
  password: 'demo-password-2026',
  approveComments: ['Checked with the supplier'],
  rejectReasons: ['Wrong VAT amount', 'Not our order'],
};

/** A fake fetch answer. */
export function jsonResponse(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}
