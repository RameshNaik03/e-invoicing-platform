# E-invoicing platform

A Java backend that reads German e-invoices (XRechnung, in UBL or CII format), checks the calculations,
finds duplicates and stores the result.

**Status:** phase 2a of 6. There is no login yet, so the app only accepts connections from your own computer.

## Supported formats

| Format | Root element | Sample |
|---|---|---|
| XRechnung UBL | `Invoice` in `urn:oasis:names:specification:ubl:schema:xsd:Invoice-2` | `samples/valid.xml` |
| XRechnung CII (UN/CEFACT Cross Industry Invoice) | `CrossIndustryInvoice` in `urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100` | `samples/valid-cii.xml` |

The app looks at the root element and its namespace to pick the format. You do not have to say which one you upload.
Both formats become the same `Invoice` object, so every rule works for both. The two samples contain the same invoice.

## Run it

You need Java 21, Maven and Docker Desktop. IntelliJ IDEA already includes Maven.

```
docker compose up -d
mvn spring-boot:run
```

In a second terminal (on Windows PowerShell, write `curl.exe` instead of `curl`):

```
curl -F "file=@samples/valid.xml" http://127.0.0.1:8080/api/invoices
curl -F "file=@samples/wrong-vat.xml" http://127.0.0.1:8080/api/invoices
curl -F "file=@samples/valid-cii.xml" http://127.0.0.1:8080/api/invoices
curl http://127.0.0.1:8080/api/invoices
```

| Command | What it does |
|---|---|
| `mvn test` | Fast tests of the reader and the rules, no database needed |
| `mvn verify` | All tests, including the real app with PostgreSQL. Start the database first |
| `docker compose down` | Stops the database and keeps your data |

## API

| Request | Answer |
|---|---|
| `POST /api/invoices` with form field `file` | 201 saved, 400 unreadable file, 409 same file uploaded before |
| `GET /api/invoices` | The newest 100 invoices |
| `GET /api/invoices/{id}` | One invoice with its problems, or 404 |

An invoice with mistakes is still saved, with status `NEEDS_REVIEW`, because an accountant must see it.

## How one upload travels through the code

```
InvoiceController -> InvoiceService -> InvoiceReader        reads the XML once, picks the parser:
                                         -> XRechnungUblParser  or  CiiInvoiceParser
                                                            file becomes an Invoice object
                                    -> InvoiceValidator     rules produce a list of findings
                                    -> InvoiceRepository    invoice and findings go to PostgreSQL
```

To add a format, write a class that implements `InvoiceParser` and add it in `InvoiceReader.withDefaultParsers()`.

| Package | Job |
|---|---|
| `api` | HTTP requests and answers |
| `service` | The order of the steps |
| `parser` | Reads the XML file |
| `validation` | One class per group of checks |
| `persistence` | All SQL |
| `domain` | Plain data: `Invoice`, `Finding`, `InvoiceStatus` |

## Design decisions

- **BigDecimal for money.** `double` cannot store 0.10 exactly.
- **The rules are plain Java.** They can be tested in milliseconds without Spring or a database.
- **DOCTYPE is forbidden in uploaded XML.** This blocks XXE attacks. The secure reading lives in one
  place (`InvoiceXml`), so every format gets the same protection.
- **The database enforces unique files.** Two uploads at the same moment cannot both be saved.

## Limits

- The rules are a selection from EN 16931 and XRechnung, not a full official validation. Codes that start
  with `LINE`, `VAT`, `DATE` or `DUP` are this project's own.
- Files are not checked against the official XSD schemas or Schematron rules.
- VAT and line amounts may differ by one cent because of rounding.
- Credit notes (type code 381) are rejected in both formats. UBL `CreditNote` documents are rejected as unknown.
- ZUGFeRD and Factur-X PDFs are not supported yet. Upload the XML on its own.
- CII dates must use format 102 (`YYYYMMDD`). If a CII invoice has several payment terms blocks, the first due date
  and the first description are used.
- The samples are simplified and use invented companies.

## Roadmap

1. **Read, check, save** (done)
2. The CII format (done), then ZUGFeRD PDFs
3. Login, roles, approval flow and audit log
4. React and TypeScript screens
5. AI explanations and data extraction from plain PDFs, confirmed by a person
6. Docker image, cloud deployment and a live demo
