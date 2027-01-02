// The shapes the Spring Boot API sends. Kept by hand next to the Java records they mirror.

export type Role = 'UPLOADER' | 'APPROVER' | 'ADMIN';

export const ALL_ROLES: Role[] = ['UPLOADER', 'APPROVER', 'ADMIN'];

export type InvoiceStatus = 'READY_FOR_APPROVAL' | 'NEEDS_REVIEW' | 'APPROVED' | 'REJECTED';

export const ALL_STATUSES: InvoiceStatus[] = ['READY_FOR_APPROVAL', 'NEEDS_REVIEW', 'APPROVED', 'REJECTED'];

export interface Me {
  username: string;
  roles: Role[];
  companyName: string;
}

export interface Finding {
  code: string;
  severity: 'ERROR' | 'WARNING';
  message: string;
  /** What the amount should be and what the invoice says. Null when no two amounts were compared. */
  expected: number | null;
  actual: number | null;
}

/** Mirrors StoredInvoice.java. Money arrives as JSON numbers. */
export interface Invoice {
  id: string;
  number: string | null;
  sellerName: string | null;
  buyerName: string | null;
  issueDate: string | null;
  dueDate: string | null;
  currency: string | null;
  netTotal: number | null;
  vatTotal: number | null;
  grossTotal: number | null;
  status: InvoiceStatus;
  uploadedAt: string;
  /** At most 200, but at least one of each kind. */
  findings: Finding[];
  /** The real number of problems. Higher than findings.length when not all of them are listed. */
  problemCount: number;
  uploadedBy: string | null;
  decidedBy: string | null;
  decidedAt: string | null;
  decisionComment: string | null;
  source: InvoiceSource;
  invoiceFormat: InvoiceFormat;
}

/** Where the data came from. AI_CONFIRMED: read by AI from a plain PDF, then checked by the uploader. */
export type InvoiceSource = 'XML' | 'PDF_ATTACHMENT' | 'AI_CONFIRMED';

export type InvoiceFormat = 'XRECHNUNG' | 'ZUGFERD' | 'OTHER' | 'UNKNOWN';

/** Mirrors InvoiceView.java. WAITING: open, and this user may decide. OPEN: open, whoever uploaded it. */
export type InvoiceView = 'ALL' | 'OPEN' | 'WAITING' | 'PROBLEMS' | 'APPROVED' | 'REJECTED';

/** InvoiceRepository.PAGE_SIZE: the most invoices one answer contains. */
export const PAGE_SIZE = 100;

export interface DashboardStatusTotal {
  status: InvoiceStatus;
  count: number;
}

export interface DashboardDailyTotals {
  date: string;
  byStatus: DashboardStatusTotal[];
}

export interface DashboardData {
  companyName: string;
  days: 7 | 30 | 90;
  invoiceCount: number;
  previousInvoiceCount: number;
  totalsByStatus: DashboardStatusTotal[];
  previousTotalsByStatus: DashboardStatusTotal[];
  invoicesPerDay: DashboardDailyTotals[];
  invoicesWithProblems: number;
  invoicesWithoutProblems: number;
  waitingForApproval: number;
  recentInvoices: Invoice[];
  recentActivity: AuditEvent[];
  /** The open invoices this user may decide. Always 0 without the APPROVER role. */
  waitingForYou: number;
  /** At most 20, problems first, then by due date. For approvers only those they may decide. */
  openInvoices: Invoice[];
  /** The last 5 decisions in the company. */
  lastDecisions: Invoice[];
}

/** GET /api/demo. Everything but `demo` only on a public demo server. */
export interface DemoInfo {
  demo: boolean;
  users?: Record<string, string>;
  password?: string;
  /** The only comments the demo accepts. */
  approveComments?: string[];
  rejectReasons?: string[];
}

/** The sample invoices a visitor of the demo can create. */
export type SampleKind = 'CORRECT' | 'WRONG_VAT' | 'MISSING_FIELDS';

export interface Settings {
  aiEnabled: boolean;
}

/** Mirrors ExplanationRepository.StoredExplanation. */
export interface Explanation {
  invoiceId: string;
  whatIsWrong: string;
  likelyCause: string;
  whatToDo: string;
  model: string;
  createdBy: string;
  createdAt: string;
}

/** Mirrors InvoiceData.java: invoice values as text, as read by the AI or typed by the person. */
export interface InvoiceData {
  number: string;
  issueDate: string;
  dueDate: string;
  paymentTerms: string;
  currency: string;
  buyerReference: string;
  sellerName: string;
  sellerTaxId: string;
  buyerName: string;
  lines: DataLine[];
  vatBreakdown: DataVat[];
  totals: DataTotals;
  notes: string;
}

export interface DataLine {
  id: string;
  itemName: string;
  quantity: string;
  unitPrice: string;
  netAmount: string;
}

export interface DataVat {
  category: string;
  rate: string;
  taxableAmount: string;
  taxAmount: string;
}

export interface DataTotals {
  lineTotal: string;
  allowances: string;
  charges: string;
  net: string;
  vat: string;
  gross: string;
  prepaid: string;
  amountDue: string;
}

/** Mirrors DraftRepository.Draft. */
export interface Draft {
  id: string;
  status: 'OPEN' | 'CONFIRMED' | 'DISCARDED';
  extracted: InvoiceData;
  model: string;
  createdBy: string;
  createdAt: string;
  closedAt: string | null;
  invoiceId: string | null;
}

export type AuditAction =
  | 'INVOICE_UPLOADED'
  | 'INVOICE_APPROVED'
  | 'INVOICE_REJECTED'
  | 'USER_CREATED'
  | 'USER_DISABLED'
  | 'LOGIN_FAILED'
  | 'INVOICE_EXPLAINED_BY_AI'
  | 'PDF_READ_BY_AI'
  | 'DRAFT_DISCARDED'
  | 'PASSWORD_RESET';

export interface AuditEvent {
  id: number;
  occurredAt: string;
  actor: string;
  action: AuditAction;
  invoiceId: string | null;
  details: string | null;
}

export interface UserSummary {
  username: string;
  roles: Role[];
  enabled: boolean;
  createdAt: string;
}
