package com.seatsync.eventservice.model;

import java.math.BigDecimal;

public final class UsdSeatPrice {
    public static final String CURRENCY = "USD";
    private static final BigDecimal MIN_PRICE = BigDecimal.valueOf(1, 2);
    private static final BigDecimal MAX_PRICE = BigDecimal.valueOf(Integer.MAX_VALUE, 2);

    private UsdSeatPrice() {}

    public static long toMinorUnits(BigDecimal price) {
        if (price.compareTo(MIN_PRICE) < 0 || price.compareTo(MAX_PRICE) > 0) {
            throw new ArithmeticException("Price is outside the supported range.");
        }
        return price.movePointRight(2).intValueExact();
    }
}
