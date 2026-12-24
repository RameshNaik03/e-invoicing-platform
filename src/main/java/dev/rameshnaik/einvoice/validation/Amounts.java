package dev.rameshnaik.einvoice.validation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Objects;

final class Amounts {

    private Amounts() {
    }

    static boolean allPresent(Object... values) {
        return Arrays.stream(values).allMatch(Objects::nonNull);
    }

    static BigDecimal round(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /** compareTo ignores trailing zeros. equals would say that 10.0 and 10.00 are different. */
    static boolean same(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) == 0;
    }

    static boolean withinOneCent(BigDecimal a, BigDecimal b) {
        return a.subtract(b).abs().compareTo(new BigDecimal("0.01")) <= 0;
    }
}
