package dev.rameshnaik.einvoice.parser;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Set;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSDocument;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.filter.FilterFactory;
import org.apache.pdfbox.io.RandomAccessInputStream;
import org.apache.pdfbox.io.RandomAccessOutputStream;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.io.RandomAccessReadView;
import org.apache.pdfbox.io.RandomAccessReadWriteBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;

/**
 * PDFBox's own parser, but with a {@link ReadingBudget}. PDFBox has no limits itself: it unpacks the internal tables of a
 * PDF completely into memory and trusts the sizes written in the file. Everything it reads, from the file and from
 * unpacked tables, comes through this class, so the budget is checked all the time.
 */
final class BoundedPdfParser extends PDFParser {

    /**
     * The compressions for internal tables. The others are for images; they allocate by the image size written in the
     * file and make no sense for a table.
     */
    private static final Set<COSName> TABLE_FILTERS = Set.of(
            COSName.FLATE_DECODE, COSName.FLATE_DECODE_ABBREVIATION,
            COSName.LZW_DECODE, COSName.LZW_DECODE_ABBREVIATION,
            COSName.ASCII85_DECODE, COSName.ASCII85_DECODE_ABBREVIATION,
            COSName.ASCII_HEX_DECODE, COSName.ASCII_HEX_DECODE_ABBREVIATION,
            COSName.RUN_LENGTH_DECODE, COSName.RUN_LENGTH_DECODE_ABBREVIATION);
    /** PDFBox allocates two table rows at once, before it reads anything. Real tables have rows of a few bytes. */
    private static final int MAX_ROW_BITS = 8 * 1024 * 1024;

    BoundedPdfParser(byte[] pdf, ReadingBudget budget) throws IOException {
        super(new BudgetedRead(new RandomAccessReadBuffer(pdf), budget));
        // Replaces the document the parent just made, which is still empty. This one creates streams with a budget.
        document = new COSDocument(null, this) {
            @Override
            public COSStream createCOSStream(COSDictionary dictionary, long start, long length) throws IOException {
                COSStream stream = new BudgetedStream(createRandomAccessReadView(start, length), budget);
                dictionary.forEach(stream::setItem);
                stream.setKey(dictionary.getKey());
                return stream;
            }

            /**
             * PDFBox asks this before it decrypts anything, also while it repairs a damaged file. It would then create
             * a key of the length written in the file, which can be hundreds of MB. Encrypted PDFs are refused anyway.
             */
            @Override
            public COSDictionary getEncryptionDictionary() {
                if (super.getEncryptionDictionary() != null) {
                    throw PdfInvoiceExtractor.encrypted();
                }
                return null;
            }
        };
    }

    /**
     * PDFBox would walk and repair the whole page tree of a damaged PDF here. The pages are never opened, and a crafted
     * tree could keep that repair busy for minutes or overflow the stack.
     */
    @Override
    protected void checkPages(COSDictionary root) throws IOException {
        if (root.getCOSDictionary(COSName.PAGES) == null) {
            throw new IOException("Page tree root must be a dictionary");
        }
    }

    /** A stream whose unpacked content counts towards the budget while it is unpacked and while it is read. */
    private static final class BudgetedStream extends COSStream {

        private final ReadingBudget budget;

        BudgetedStream(RandomAccessReadView content, ReadingBudget budget) throws IOException {
            super(null, content);
            this.budget = budget;
        }

        /** PDFBox reads the internal tables of a PDF through this method only. */
        @Override
        public RandomAccessRead createView() throws IOException {
            List<COSName> filters = filters();
            checkRowSize(getDictionaryObject(COSName.DP));
            checkRowSize(getDictionaryObject(COSName.DECODE_PARMS));
            InputStream in = createRawInputStream();
            RandomAccessReadWriteBuffer unpacked = null;
            for (int i = 0; i < Math.max(1, filters.size()); i++) {
                unpacked = new RandomAccessReadWriteBuffer();
                try (InputStream packed = in; OutputStream out = new BudgetedOutput(unpacked, budget)) {
                    if (filters.isEmpty()) {
                        packed.transferTo(out);
                    } else {
                        FilterFactory.INSTANCE.getFilter(filters.get(i)).decode(packed, out, this, i);
                    }
                }
                unpacked.seek(0);
                in = new RandomAccessInputStream(unpacked);
            }
            return new BudgetedRead(unpacked, budget);
        }

        private List<COSName> filters() throws IOException {
            COSBase filter = getFilters();
            List<? extends COSBase> all = filter == null ? List.of()
                    : filter instanceof COSArray array ? array.toList() : List.of(filter);
            for (COSBase one : all) {
                if (!(one instanceof COSName name) || !TABLE_FILTERS.contains(name)) {
                    throw new IOException("Unsupported compression of an internal PDF table");
                }
            }
            return all.stream().map(COSName.class::cast).distinct().toList();
        }

        private static void checkRowSize(COSBase params) {
            if (params instanceof COSArray array) {
                for (int i = 0; i < array.size(); i++) {
                    if (array.getObject(i) instanceof COSDictionary one) {
                        checkRowSize(one);
                    }
                }
            } else if (params instanceof COSDictionary one) {
                int columns = one.getInt(COSName.COLUMNS, 1);
                int colors = one.getInt(COSName.COLORS, 1);
                int bits = one.getInt(COSName.BITS_PER_COMPONENT, 8);
                if (columns < 1 || colors < 1 || colors > 32 || bits < 1 || bits > 32
                        || (long) columns * colors * bits > MAX_ROW_BITS) {
                    throw ReadingBudget.tooComplex();
                }
            }
        }
    }

    private static final class BudgetedOutput extends FilterOutputStream {

        private final ReadingBudget budget;

        BudgetedOutput(RandomAccessReadWriteBuffer target, ReadingBudget budget) {
            super(new RandomAccessOutputStream(target));
            this.budget = budget;
        }

        @Override
        public void write(int b) throws IOException {
            budget.step();
            out.write(b);
        }

        @Override
        public void write(byte[] b, int offset, int length) throws IOException {
            budget.check();
            out.write(b, offset, length);
        }
    }

    /** Passes everything on and checks the budget at every read. */
    private static final class BudgetedRead implements RandomAccessRead {

        private final RandomAccessRead source;
        private final ReadingBudget budget;

        BudgetedRead(RandomAccessRead source, ReadingBudget budget) {
            this.source = source;
            this.budget = budget;
        }

        @Override
        public int read() throws IOException {
            budget.step();
            return source.read();
        }

        @Override
        public int read(byte[] b, int offset, int length) throws IOException {
            budget.step();
            return source.read(b, offset, length);
        }

        /** Counts too: some loops in PDFBox only ask this and read nothing. */
        @Override
        public boolean isEOF() throws IOException {
            budget.step();
            return source.isEOF();
        }

        @Override
        public long getPosition() throws IOException {
            return source.getPosition();
        }

        @Override
        public void seek(long position) throws IOException {
            source.seek(position);
        }

        @Override
        public void rewind(int bytes) throws IOException {
            source.rewind(bytes);
        }

        @Override
        public long length() throws IOException {
            return source.length();
        }

        @Override
        public boolean isClosed() {
            return source.isClosed();
        }

        @Override
        public RandomAccessReadView createView(long start, long length) throws IOException {
            return source.createView(start, length);
        }

        @Override
        public void close() throws IOException {
            source.close();
        }
    }
}
