# E-invoicing platform

This app checks German e-invoices for mistakes, and a person then approves or rejects each one.

Live demo: https://e-invoicing-v90i.onrender.com (the first visit can take about a minute, because the free server sleeps).

![The overview: 16 invented invoices wait for a decision, the four with problems come first and are marked yellow](docs/invoice.png)

A Java backend that reads German e-invoices (XRechnung in UBL or CII format, and ZUGFeRD / Factur-X PDFs),
checks the calculations, finds duplicates and stores the result. Logged-in users with the right role then approve
or reject each invoice, and every step is written to an audit log. A React screen in `frontend/` does all of this
in the browser. Optional AI help (switched off by default) explains problems in plain words and reads plain PDFs
that have no invoice data inside; a person checks and confirms every value it reads.

**Status:** all 6 phases done. One Docker image holds the screens and the API, and a Render Blueprint deploys it
behind HTTPS with a PostgreSQL database, optionally as a public demo.

## Supported formats

| Format | Root element | Sample |
|---|---|---|
| XRechnung UBL | `Invoice` in `urn:oasis:names:specification:ubl:schema:xsd:Invoice-2` | `samples/valid.xml` |
| XRechnung CII (UN/CEFACT Cross Industry Invoice) | `CrossIndustryInvoice` in `urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100` | `samples/valid-cii.xml` |
| ZUGFeRD / Factur-X PDF | A PDF with the invoice XML (UBL or CII) as an attachment | `samples/valid-zugferd.pdf` |
| Plain PDF, only with [AI help](#ai-help) | A printed page without invoice data inside | `samples/plain-invoice.pdf` |

The app looks at the content to pick the format, never at the file name. A file that starts with `%PDF-` is a PDF.
For XML, the root element and its namespace decide. All formats become the same `Invoice` object, so every rule
works for all of them. The three samples contain the same invoice.

**PDF invoices.** The invoice XML must be attached under one of these names (upper and lower case do not matter):
`factur-x.xml`, `zugferd-invoice.xml` or `xrechnung.xml`. Exactly one such attachment is allowed. Only the XML counts;
the visible page is for people. The original PDF is stored, not only the XML.

**Profiles.** The ZUGFeRD / Factur-X profiles MINIMUM and BASIC WL carry only a summary, not a full invoice, so they
are rejected, in a PDF and as plain CII XML. BASIC, EN 16931 (COMFORT), EXTENDED and XRECHNUNG are read.

## Run it

You need Java 21, Maven and Docker Desktop. IntelliJ IDEA already includes Maven.

The first start needs a first admin. Choose your own password (at least 12 characters); it is stored only as a
BCrypt hash. Once any user exists, these variables are ignored and you can remove them.

```
docker compose up -d db
$env:BOOTSTRAP_ADMIN_USERNAME = "admin"          # on macOS / Linux: export BOOTSTRAP_ADMIN_USERNAME=admin
$env:BOOTSTRAP_ADMIN_PASSWORD = "choose-a-long-password"
mvn spring-boot:run
```

### The screens

You also need Node.js 22 or newer. In a second terminal:

```
cd frontend
npm install        # only the first time
npm run dev
```

Open http://127.0.0.1:5173 and log in. The Vite dev server passes every `/api` request on to Spring Boot on port
8080, so the browser sees a single address. This is the way to work on the code; the Docker image below is the way
it runs on a server.

| Screen | Who sees it | What it does |
|---|---|---|
| Start page | everyone | An example invoice with a wrong VAT to try yourself, what the app can and cannot do, and the login. A wrong login shows "Wrong username or password."; after 5 wrong ones the username waits 15 minutes. On a demo server also "Start as uploader" and "Start as approver" |
| Overview | any user | How many invoices wait for your decision (only those you may decide), the 20 most urgent ones with problems first, the last 30 days and the last decisions. Uploaders can add an invoice here |
| Waiting | APPROVER | The open invoices you may decide. Your own uploads are not here |
| Problems | any user | All invoices in which the app found a problem |
| Invoices | any user | One row per invoice: what the check found and what a person decided. Filter by open, approved or rejected |
| Add an invoice | UPLOADER | Choose or drop an XML or PDF file; you land on the new invoice. With AI help on, a plain PDF gets a "Read with AI" button. On a demo server: buttons that create sample invoices instead |
| Invoice | any user | The problem in one sentence, amounts, details, the six checks, the decision, history, and a link to the original file. Approvers also choose reject or approve, with a reason, and are told up front when a rule stops them (own upload, already decided, comment missing). With AI help on, an invoice with problems has an "Explain with AI" button |
| Check what the AI read | the UPLOADER who had the PDF read | The PDF next to a form with the values the AI read. Correct them, then Confirm or Discard |
| Change password | any user except the demo users | Your current password and the new one, twice |
| Users, Audit history | ADMIN | Users (create, reset password, disable) and the audit log |

**The app checks, you decide.** Yellow always means that the app found a problem. The rules' findings are grouped into six checks: required fields, line amounts, VAT,
totals, dates and duplicates (`frontend/src/checks.ts`). A test reads the codes from the Java source and fails if a
code belongs to no check or to two. For wrong amounts the page shows "On the invoice" and "Should be". Both numbers
are stored with the finding, never read out of its text, and the text below does not repeat them; findings saved before version 4 of the database show only
their message.

The menu shows only what your roles allow. That is only a convenience: the server checks the role on every request.

| Command (in `frontend/`) | What it does |
|---|---|
| `npm test` | The frontend tests (Vitest, no browser or server needed) |
| `npm run typecheck` | Checks the TypeScript types |
| `npm run build` | Builds the files for production into `frontend/dist/` |

### With curl

The admin creates an uploader and an approver, then the uploader uploads and the approver
decides. The lines are written for bash (macOS, Linux, Git Bash). In PowerShell, write `curl.exe` instead of `curl`.
For the lines with JSON: PowerShell 7.3 or newer accepts single quotes, `-d '{"reason":"Wrong buyer"}'`. Windows
PowerShell 5.1 drops the quotes inside the JSON, so there save the JSON in a file and send it with `-d "@user.json"`.

```
curl -u admin:choose-a-long-password -H "Content-Type: application/json" -d "{\"username\":\"anna\",\"password\":\"anna-long-password\",\"roles\":[\"UPLOADER\"]}" http://127.0.0.1:8080/api/users
curl -u admin:choose-a-long-password -H "Content-Type: application/json" -d "{\"username\":\"ben\",\"password\":\"ben-long-password\",\"roles\":[\"APPROVER\"]}" http://127.0.0.1:8080/api/users

curl -u anna:anna-long-password -F "file=@samples/valid.xml" http://127.0.0.1:8080/api/invoices
curl -u anna:anna-long-password -F "file=@samples/wrong-vat.xml" http://127.0.0.1:8080/api/invoices
curl -u anna:anna-long-password -F "file=@samples/valid-zugferd.pdf" http://127.0.0.1:8080/api/invoices
curl -u anna:anna-long-password http://127.0.0.1:8080/api/invoices

curl -u ben:ben-long-password -X POST http://127.0.0.1:8080/api/invoices/{id}/approve
curl -u ben:ben-long-password -H "Content-Type: application/json" -d "{\"reason\":\"Wrong buyer\"}" http://127.0.0.1:8080/api/invoices/{id}/reject
curl -u admin:choose-a-long-password http://127.0.0.1:8080/api/audit-events
```

| Command | What it does |
|---|---|
| `mvn test` | Fast tests of the reader and the rules, no database needed |
| `mvn verify` | All tests, including the real app with PostgreSQL. Start the database first. The tests create their own users in a separate schema |
| `docker compose down` | Stops everything and keeps your data |

### As a Docker image

The `Dockerfile` builds the screens and the jar and puts both in one small image. Spring Boot then serves the screens
and the API on one address. No Node.js or Maven is needed on the machine, only Docker:

```
docker compose up --build -d
```

Open **http://localhost:8080** (write `localhost`, not `127.0.0.1`: the image marks the session cookie `Secure`, and
browsers accept that over plain HTTP only on `localhost`). This uses your normal local database, so set
`BOOTSTRAP_ADMIN_USERNAME` / `BOOTSTRAP_ADMIN_PASSWORD` first if it has no users yet. It uses port 8080, so
run `docker compose stop app` before `mvn spring-boot:run`. `docker compose up -d db` starts only the database.

The image runs as a normal user (not root), listens on `PORT` (default 8080) and reports its state at
`/api/health`. It contains no password or key: everything comes from these environment variables.

| Variable | What it is |
|---|---|
| `DATABASE_URL` | `postgresql://user:password@host:port/name`, as cloud platforms give it. Or the three below |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | `jdbc:postgresql://host:port/name` and the login. They win over `DATABASE_URL` |
| `BOOTSTRAP_ADMIN_USERNAME`, `BOOTSTRAP_ADMIN_PASSWORD` | The first admin, only while there are no users |
| `NEW_COMPANY_NAME`, `NEW_COMPANY_ADMIN_USERNAME`, `NEW_COMPANY_ADMIN_PASSWORD` | Another company with its first admin, see [Companies](#companies) |
| `RESET_ADMIN_USERNAME`, `RESET_ADMIN_PASSWORD` | A new password for an admin who forgot it, see [Forgotten passwords](#forgotten-passwords) |
| `DEMO_MODE`, `DEMO_PASSWORD`, `DEMO_SAMPLES_PER_HOUR` | A public demo, see [Live demo](#live-demo) |
| `AI_ENABLED`, `AI_MODEL`, `ANTHROPIC_API_KEY` | AI help, see [AI help](#ai-help). Off by default |
| `PORT` | The port inside the container, default 8080 |

## Deploy to Render

`render.yaml` is a Render Blueprint: one web service built from the `Dockerfile`, and one PostgreSQL database that only
the web service can reach. Render ends HTTPS at its proxy and gives the app an `https://<name>.onrender.com` address.

1. Push the project to GitHub and let CI pass.
2. In the Render dashboard, choose **New → Blueprint** and pick the repository. Render reads `render.yaml` and shows
   what it will create and what it costs.
3. Render asks for the values marked `sync: false`: `BOOTSTRAP_ADMIN_USERNAME`, `BOOTSTRAP_ADMIN_PASSWORD` (your own,
   at least 12 characters) and `DEMO_PASSWORD` (anyone will see this one).
4. When the deploy is green, open the address, log in as the admin and check `https://<name>.onrender.com/api/health`.
5. Delete `BOOTSTRAP_ADMIN_PASSWORD` in the service's Environment settings: it is no longer needed.

Later pushes deploy themselves once CI has passed for the commit (`autoDeployTrigger: checksPass`).

**Plans and cost** (Render's prices, checked in December 2026; check them again before you start):

| | Free | Smallest paid plan |
|---|---|---|
| Web service | Sleeps after 15 minutes without visitors; the next visit waits about a minute. 750 hours a month | `0.5c-512mb`, $7 a month, always on |
| PostgreSQL | 1 GB, no backups, **deleted 30 days after creation** (after 14 days' grace) | `0.1c-256mb`, $6 a month, with backups |

`render.yaml` starts with both on `free`, which is enough for a short demo. For anything you want to keep, change
the database `plan` before the first deploy. Without demo mode, the app is a normal private installation: only the
users the admin creates can log in.

## API

Every request needs a login: either HTTP Basic (scripts, curl) or the session cookie from `/api/login` (the browser).
Without one the answer is 401 with `{"message":"Please log in."}`; with the wrong role it is 403. After 5 wrong
passwords for one username within 15 minutes, every login with that username gets 429 with
`{"message":"Too many failed logins. Try again in 15 minutes."}` and a `Retry-After` header, for 15 minutes.

| Request | Who | Answer |
|---|---|---|
| `GET /api/health` | everyone | `{"status":"UP"}`, or 503 `{"status":"DOWN"}` when the database does not answer |
| `GET /api/demo` | everyone | `{"demo":false}`, or on a demo server the demo usernames, their password and the allowed comments |
| `GET /api/csrf` | everyone | Sets the `XSRF-TOKEN` cookie. Call it before logging in |
| `POST /api/login` with `{"username", "password"}` and header `X-XSRF-TOKEN` | everyone | 200 with your username and roles and a session cookie, 401 wrong login, 429 too many wrong logins |
| `POST /api/logout` with header `X-XSRF-TOKEN` | logged-in browser | 204, the session ends |

| Request | Who | Answer |
|---|---|---|
| `POST /api/invoices` with form field `file` | UPLOADER | 201 saved, 400 unreadable file, 409 same file uploaded before in your company |
| `POST /api/demo/invoices` with `{"kind": "CORRECT"}`, `"WRONG_VAT"` or `"MISSING_FIELDS"` | `demo-uploader` | Only on a demo server: 201 a new sample invoice, 429 with `Retry-After` when the hourly limit is reached. 404 everywhere else |
| `GET /api/invoices`, optional `?view=` `ALL`, `OPEN`, `WAITING`, `PROBLEMS`, `APPROVED` or `REJECTED`, and `&after={id}` | any user | The newest 100 invoices of this view with their problems, or the next 100 after the one with that id. `WAITING` holds only open invoices you may decide, so it is empty without the APPROVER role. A problem found by comparing two amounts also has `expected` and `actual` |
| `GET /api/invoices/{id}` | any user | One invoice with its problems, or 404 |
| `POST /api/invoices/{id}/approve`, optional body `{"comment": "..."}` | APPROVER | 200, 400 comment missing, 403 own upload, 404, 409 already decided |
| `POST /api/invoices/{id}/reject`, body `{"reason": "..."}` | APPROVER | same as approve |
| `GET /api/invoices/{id}/file` | any user | The file exactly as uploaded: a PDF opens in the browser, XML is downloaded. 404 if there is no such invoice |
| `GET /api/invoices/{id}/history` | any user | The audit events of one invoice |
| `GET /api/me` | any user | Your username and roles |
| `POST /api/me/password` with `{"currentPassword", "newPassword"}` | any user except the demo users | A new password for yourself. This browser stays logged in, your other sessions end. 400 current password wrong or new one not allowed, 403 demo user, 429 too many wrong ones |
| `GET /api/users`, `POST /api/users` with `{"username", "password", "roles"}` | ADMIN | List or create users |
| `POST /api/users/{username}/disable` | ADMIN | The user can no longer log in, and an open browser session of theirs ends at its next request |
| `POST /api/users/{username}/password` with `{"password"}` | ADMIN | A new password for another user of the company. Their open sessions end. 400 too short or your own account, 404 |
| `GET /api/audit-events` | ADMIN | The newest 100 audit events |

AI help (see [AI help](#ai-help)). Only the two requests that ask the AI something new (a new explanation, reading
a new PDF) need it switched on; otherwise they answer 503 "AI help is switched off on this server." Stored
explanations and open drafts can still be read, confirmed and discarded.

| Request | Who | Answer |
|---|---|---|
| `GET /api/settings` | any user | `{"aiEnabled": true or false}` |
| `GET /api/invoices/{id}/explanation` | any user | The stored explanation, or 404 if nobody asked for one |
| `POST /api/invoices/{id}/explanation` | any user | Asks the AI once and stores the answer; later calls return the stored one. 400 if the invoice has no problems |
| `POST /api/drafts` with form field `file` | UPLOADER | 201 a draft with the values the AI read (200 if you already have an open draft of this file). 400 not a PDF, or a PDF with invoice data inside; 409 file already uploaded |
| `GET /api/drafts/{id}`, `GET /api/drafts/{id}/file` | UPLOADER | The draft, or its PDF |
| `POST /api/drafts/{id}/confirm` with the checked values | the UPLOADER who created it | 201 the new invoice, after the normal rules. 400 a value is not readable, 403 someone else's draft, 409 already closed |
| `POST /api/drafts/{id}/discard` | the UPLOADER who created it | 200, the draft is closed and nothing is saved |

An upload of a plain PDF answers 400 with `"code": "PDF_WITHOUT_INVOICE_DATA"`, so the screen knows to offer AI help.

An invoice with mistakes is still saved, with status `NEEDS_REVIEW`, because an accountant must see it.

## Roles and the approval flow

| Role | May do |
|---|---|
| `UPLOADER` | Upload invoices, view invoices |
| `APPROVER` | View invoices, approve or reject them |
| `ADMIN` | Create and disable the users of the company, read its audit log |

A user can have several roles. There is no self-registration: an admin creates every account.

```
upload -> READY_FOR_APPROVAL --approve (comment optional)----> APPROVED
       \                    \--reject (reason required)-----> REJECTED
        -> NEEDS_REVIEW ------approve (comment required)----> APPROVED
                            \--reject (reason required)-----> REJECTED
```

- **Four-eyes rule.** Nobody approves or rejects an invoice they uploaded themselves, even with both roles.
  The database checks this too.
- **A decision is final.** APPROVED and REJECTED cannot change again (409).
- **No lost decisions.** If two approvers click at the same moment, exactly one wins; the other gets 409. The update
  only succeeds if the status is still the one the rules were checked against.
- The rules are plain Java in `ApprovalPolicy`, tested without Spring or a database.

## Companies

Several companies can use one server. Every user belongs to exactly one, and sees only its invoices, files, drafts,
AI explanations, users and audit events. Inside a company, the roles above decide who may do what.

- **Never from the request.** The company comes from the account that is logged in. No address, header or form field can
  choose another one.
- **Another company's id does not exist.** It gets the same 404 as an id that was never used.
- **Duplicates count per company.** The same file or invoice number in another company causes no error and no warning.
- **Checked twice.** Every query asks for the company, and the database itself refuses an uploader, approver or AI
  draft from another company.
- **Usernames exist once on the whole server**, because the login does not ask for a company.

At first there is one company, `Default Company`, which also holds everything from before there were companies. There
is no request that creates another one. Set these variables, start the app once, and then remove them:

```
$env:NEW_COMPANY_NAME = "Example GmbH"
$env:NEW_COMPANY_ADMIN_USERNAME = "example-admin"
$env:NEW_COMPANY_ADMIN_PASSWORD = "choose-a-long-password"
```

The log says whether it worked. The new admin then creates the other users of that company.

## Forgotten passwords

Whoever still knows their password changes it with "Change password" in the menu.

An admin gives a user of the same company a new password on the Admin page. The old one stops working at once, the
user's open sessions end, and the audit log records it. Nobody can read the old password: only its hash is stored.

An admin who cannot log in, and has no other admin to ask, needs access to the server. In PowerShell:

```
$env:RESET_ADMIN_USERNAME = "admin"
$secret = Read-Host "New password" -AsSecureString     # hidden, and not in the command history
$env:RESET_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new("", $secret).Password
docker compose up --build -d
docker compose logs app | Select-String "password of"  # says whether it worked
Remove-Item Env:RESET_ADMIN_USERNAME, Env:RESET_ADMIN_PASSWORD
docker compose up -d                                   # starts again without the password in the settings
```

This works only for an active admin account, and changes only its password. There is no "forgot password" link on the
login page: the app knows no email address, so it could not check who is asking.

## Audit log

Every upload, approval, rejection, new user, disabled user, password reset or change, and failed or blocked login is
written to `audit_event`, with who, when and which invoice. Each event is saved in the same transaction as the change, so there is never a change without
its record. The table is **append-only**: a database trigger refuses `UPDATE`, `DELETE` and `TRUNCATE`, so even a bug
in the app cannot change history. A failed login with a username that does not exist belongs to no company, so it is
stored but no admin sees it in the app.

AI help adds three events: `INVOICE_EXPLAINED_BY_AI`, `PDF_READ_BY_AI` and `DRAFT_DISCARDED`. When a draft is
confirmed, the upload event says which model read it, who confirmed it and which fields the person changed.

## AI help

Two optional helpers use Anthropic's Claude API (model `claude-opus-5-6`). They are **switched off by default**.

1. **Explain with AI.** For an invoice with problems, the AI writes what is wrong, the likely cause and what to do.
   It gets only the values and findings from the database, never the file. The answer is stored once per invoice,
   marked "AI explanation (can be wrong)", and changes no status: the fixed rules still decide.
2. **Read a plain PDF.** A PDF without invoice data inside is normally refused. With AI help on, the uploader can have
   the AI read the values. They land in a draft, not an invoice. The uploader checks every value with the PDF shown
   next to the form, corrects what is wrong and confirms. Only then does the invoice go through the same rules as any
   upload, saved with source `AI_CONFIRMED`. The four-eyes rule still applies: another person approves it, and the
   invoice screen tells them the values were read by AI and links to the PDF, so they can compare too.

The AI is told to copy values exactly as printed and never calculate or correct them, so a wrong total stays wrong
and the rules can catch it. Text inside the PDF is treated as data, not as instructions.

**Switch it on:**

```
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
$env:AI_ENABLED = "true"                          # on macOS / Linux: export AI_ENABLED=true
mvn spring-boot:run
```

`AI_MODEL` changes the model. Claude Opus 5.6 needs an organization with 30-day data retention (not zero data
retention); for that case, use `AI_MODEL=claude-opus-5-5`. If Claude declines a request, the server-side fallback
lets another model answer, and the stored model name says which one did.

**Privacy.** With AI help on, invoice values (explanations) or the whole PDF (reading) are sent to Anthropic, but
only when a person clicks the button. The screens say so next to each button. Check this fits your data protection
rules before you switch it on for real invoices.

**Cost.** Billed to your Anthropic Console organization: roughly 2 to 3 cents per explanation and 5 to 10 cents
per one-page PDF read (estimates, not measured). Each explanation is asked for only once per invoice.

**Without an account.** The tests use a fake AI and never call the API. To click through the AI screens for free,
run `RunWithFakeAi` from the test code (in IntelliJ: right-click, Run) next to `npm run dev`. It uses the test
schema `integration_test`.

## Live demo

With `DEMO_MODE=true` (as in `render.yaml`) the app becomes a public demo:

- A banner on every page says that the invoices are invented and that all visitors share the same data.
- **No files.** The server refuses uploads and everything about AI drafts (403), for every user. Instead,
  `demo-uploader` has buttons that create a sample invoice: correct, wrong VAT, or missing fields (no due date and no
  buyer reference). Five invented sellers with different amounts take turns; the issue date is today and the due
  date is in 30 days. Each one gets a new number such as `DEMO-20261226-7F3A9C21B4`, so every visitor can click every
  button. It is an XML file that goes through the normal reader, rules, database and audit log.
- **No free text.** Comments and rejection reasons come from a short fixed list. The server answers 400 for any other
  text. The page shows reasons to approve only for approving, and reasons to reject only for rejecting.
- **No AI, but an example.** Samples with problems show a fixed text labelled "Example of an AI explanation, prepared
  in advance". No AI is called.
- **A limit.** 60 sample invoices per hour for all visitors together (`DEMO_SAMPLES_PER_HOUR`). It is counted in the
  database, so a restart does not reset it.
- **Its own database.** The app refuses to start with `DEMO_MODE=true` if the database contains any invoice that
  `demo-uploader` did not create, because every visitor would see it. Start a demo with an empty database.
- On every start it makes sure `demo-uploader` (UPLOADER) and `demo-approver` (APPROVER) exist, are enabled and have
  `DEMO_PASSWORD`, so changing that variable and redeploying is enough. The start page has a button
  for each. Create an invoice as one, approve it as the other.
- There is no demo admin, because an admin could create and disable users. Your own admin from
  `BOOTSTRAP_ADMIN_*` keeps its private password.
- The demo users are not throttled: their password is public anyway, so throttling would only let anyone lock them.
- AI help cannot be on: the app refuses to start with `DEMO_MODE=true` and `AI_ENABLED=true`, because visitors
  could run up the bill.

**Starting the demo again with empty data.** The audit log refuses deletes on purpose, so the demo is not reset by a
script. Delete the database in the Render dashboard and create a new one with the same name (or let the free
database expire), then redeploy: the app creates the tables, the admin and the demo users again.

## How one upload travels through the code

```
SecurityConfig       checks the login and the role first
InvoiceController -> InvoiceService -> InvoiceReader        a PDF first gives up its invoice XML
                                                            (PdfInvoiceExtractor), then the XML is read
                                                            once and the parser is picked:
                                         -> XRechnungUblParser  or  CiiInvoiceParser
                                                            file becomes an Invoice object
                                    -> InvoiceValidator     rules produce a list of findings
                                    -> InvoiceRepository    invoice and findings go to PostgreSQL
                                    -> AuditLog             INVOICE_UPLOADED, in the same transaction
```

To add a format, write a class that implements `InvoiceParser` and add it in `InvoiceReader.withDefaultParsers()`.

| Package | Job |
|---|---|
| `api` | HTTP requests and answers |
| `security` | Login, roles, failed-login auditing and throttling |
| `ai` | The only code that talks to Claude (`ClaudeAssistant`), behind the `AiAssistant` interface |
| `service` | The order of the steps |
| `parser` | Reads the XML file, or the XML inside a PDF |
| `validation` | One class per group of checks |
| `persistence` | All SQL |
| `domain` | Plain data and rules: `Invoice`, `Finding`, `InvoiceStatus`, `Role`, `ApprovalPolicy` |

## Design decisions

- **BigDecimal for money.** `double` cannot store 0.10 exactly.
- **The rules are plain Java.** They can be tested in milliseconds without Spring or a database.
- **DOCTYPE is forbidden in uploaded XML.** This blocks XXE attacks. The secure reading lives in one
  place (`InvoiceXml`), so every format gets the same protection.
- **Uploaded PDFs are untrusted.** Apache PDFBox (the only PDF library) reads the attachment list and the one
  invoice attachment. Pages, fonts, scripts, links, actions and other attachments are never opened or run.
  The attachment is decompressed by our own code, which stops above 5 MB, so a small "zip bomb" cannot fill the
  memory. The attachment list is walked with a depth limit and a loop check. Encrypted PDFs are refused.
  If PDFBox fails on a damaged file, the user gets a clear 400 answer, not a server error.
- **The database enforces unique files.** Two uploads at the same moment cannot both be saved.
- **Passwords are stored as BCrypt hashes**, never in plain text, and the API never returns them. Passwords must be
  12 to 72 bytes long (BCrypt ignores everything after 72 bytes, so longer ones are refused, not cut silently).
- **Two ways to log in, one set of rules.** Scripts use HTTP Basic: the password is checked on every request and no
  session is created. The browser logs in once at `/api/login` and gets a session cookie that JavaScript cannot
  read (`HttpOnly`), that other sites cannot send along (`SameSite=Strict`) and that ends after 30 minutes without
  use. Both use the same user check, so failed browser logins are audited too.
- **CSRF protection for the browser.** Because a cookie is sent automatically, every changing browser request must
  also carry the token from the `XSRF-TOKEN` cookie in the `X-XSRF-TOKEN` header. Another website cannot read that
  cookie, so it cannot forge the request. Requests with an `Authorization` header (Basic) skip this check, because
  a browser never adds that header by itself.
- **No browser login box.** A 401 answer has no `WWW-Authenticate` header, so the browser shows our login page,
  not its own pop-up.
- **The screen explains, the server decides.** The frontend repeats the approval rules only to explain them
  before you click (`frontend/src/rules.ts`). The server checks every rule again.
- **No router library.** The page lives in the URL hash (`#/invoices/{id}`), read by a few lines in
  `frontend/src/router.ts`. Reload, links and the back button work.
- **Text is never inserted as HTML**, so a seller name like `<script>` in an invoice is shown, not run.
- **Users are disabled, never deleted**, so every name in the audit log and on an invoice stays a real account.
- **The AI suggests, a person decides.** Nothing the AI reads becomes an invoice without a person's Confirm, and an
  explanation never changes a status. The AI answers in a fixed JSON shape (structured outputs), so the server never
  has to guess what it meant. All values are text, so the server, not the AI, decides whether `1.190,00` is a number
  and tells the person in plain words if it is not.
- **Only the person who had the PDF read can confirm it**, so the audit log always names who checked the values.
- **One image, one address.** The screens are built into the jar and served by Spring Boot, so there is no CORS and
  the cookies work exactly as in development. The image is built in three steps (Node, Maven, Java runtime), and
  only the last one ships, without build tools or source code. `.dockerignore` lets in only `pom.xml`, `src/main`
  and `frontend`, so a local `.env` file can never end up in the image.
- **HTTPS ends at the cloud proxy.** The `prod` profile believes the proxy's `X-Forwarded-Proto` header, so the app
  knows the visitor used HTTPS: the CSRF cookie becomes `Secure` and HSTS is sent. The session cookie is always
  `Secure` under `prod`. This is safe only because nothing but the proxy can reach the container.
- **A strict Content-Security-Policy.** The browser runs only scripts and styles from this server, and only this
  server may show the app in a frame. Even if HTML got into a page, it could not load or run code.
- **The font is our own file.** Atkinson Hyperlegible Next comes from npm and is served by the app, because the policy
  blocks other sites. It also blocks fonts inside the CSS, so the build never puts small files there
  (`assetsInlineLimit: 0`).
- **Login throttling per username, not per address.** Behind a proxy the visitor's address comes from a header that
  is easy to fake, so the count is per username. A blocked username is refused before the password is checked, so
  guessing gains nothing. Unknown usernames are counted the same way, so the answer never reveals which accounts
  exist. The price: anyone who knows a username can block it for 15 minutes. At most 10,000 usernames are
  remembered, and one with recent failures is never dropped early, so trying thousands of made-up names cannot
  wipe a count. If the list is ever full of recent failures (only during an attack), usernames not on it are
  refused until entries expire.
- **The audit log cannot be flooded.** It can never be cleaned, so a blocked username adds one entry per block, not
  one per attempt, and a typed username is stored with at most 100 characters.
- **A disabled user is out at once.** Every browser request checks that the account is still enabled, so disabling
  someone ends their open session immediately, not after its 30 minutes.

## Limits of AI help

- The AI can misread a value. That is why the person checks every value against the PDF; the rules then catch
  totals that do not add up, but not, for example, a wrong but plausible VAT ID.
- A draft keeps line number, item, quantity, unit price and amount per line. Discounts and charges per line, item
  codes and addresses are not read. Totals for discounts, charges and prepaid amounts must be entered by hand.
- Only tested with the fake AI and the generated sample `samples/plain-invoice.pdf` (written by
  `WritePlainSamplePdf` in the test code). Scanned and real-world PDFs have not been tried against the real API yet.
- Only PDFs up to 5 MB, like every upload. Drafts that are never confirmed or discarded stay in the database.
- There is no limit per user on how often AI help is used.

## Limits

- The rules are a selection from EN 16931 and XRechnung, not a full official validation. Codes that start
  with `LINE`, `VAT`, `DATE` or `DUP` are this project's own.
- The specification identifier of the file (UBL `CustomizationID`, CII `GuidelineSpecifiedDocumentContextParameter`)
  decides which rules apply. The buyer reference (`BR-DE-15`) is required only if the identifier contains
  "xrechnung", so Factur-X invoices do not need one. A file without an identifier gets `BR-01` instead. Values
  confirmed from a plain PDF have no identifier, so neither rule applies to them.
- Files are not checked against the official XSD schemas or Schematron rules.
- VAT and line amounts may differ by one cent because of rounding.
- Credit notes (type code 381) are rejected in both formats. UBL `CreditNote` documents are rejected as unknown.
- **PDF/A-3 conformity is not checked**, and **the visible page is not compared with the XML**. A PDF whose page
  shows different amounts than its XML is accepted with the XML's amounts. The sample PDF itself is not PDF/A-3
  (its font is not embedded); it is built by `WriteSamplePdf` in the test code.
- PDF attachments must be uncompressed or use plain FlateDecode, which is what ZUGFeRD and Factur-X files use.
  Password-protected and encrypted PDFs are refused. The XMP metadata of the PDF is not read.
- CII dates must use format 102 (`YYYYMMDD`). If a CII invoice has several payment terms blocks, the first due date
  and the first description are used.
- **HTTPS only through a proxy.** The app itself speaks plain HTTP. HTTP Basic sends the password with every
  request, so without the `prod` profile the app listens only on 127.0.0.1, and the `prod` profile must only run
  behind an HTTPS proxy such as Render's.
- The screens are in English only. The audit history shows at most the newest 100 events.
- **The login throttle lives in memory.** It resets when the app restarts and is not shared if several instances
  run. It counts per username, so it does not stop someone from trying one password against many usernames, and
  anyone can block a known username for 15 minutes. There is no limit on requests in general: BCrypt makes every
  login deliberately slow (about 0.1 s), so many login requests at once can load the CPU of a small plan, and each
  wrong password still adds one audit entry.
- **On Render, only the demo has been tried.** The live demo runs there behind Render's HTTPS proxy, with the `prod`
  profile and demo mode on. A private installation (without demo mode) has not been tried on Render yet.
- The free Render database is deleted after 30 days, and the free web service sleeps, so the first visit after a
  quiet time waits about a minute.
- A disabled user cannot be enabled again through the API.
- Invoices uploaded before phase 3 have no uploader, so the four-eyes rule cannot apply to them.
- The samples use invented companies. `valid.xml`, `valid-cii.xml` and the XML inside `valid-zugferd.pdf` pass the
  official KoSIT validator (1.6.3, XRechnung 3.0.2 configuration of 2026-08-31). The other samples are simplified and
  have mistakes on purpose.

## Roadmap

1. **Read, check, save** (done)
2. **The CII format and ZUGFeRD / Factur-X PDFs** (done)
3. **Login, roles, approval flow and audit log** (done)
4. **React and TypeScript screens** (done)
5. **AI explanations and data extraction from plain PDFs, confirmed by a person** (done)
6. **Docker image, cloud deployment and a live demo** (done)

Ideas for later: paging in the audit history, enabling a disabled user, a shared login throttle (for
several instances), and checks against the official XRechnung Schematron rules.
