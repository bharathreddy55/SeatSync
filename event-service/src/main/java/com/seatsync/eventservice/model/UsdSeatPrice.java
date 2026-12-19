package com.seatsync.eventservice.model;

import java.math.BigDecimal;

public final class UsdSeatPrice {
    public static final String CURRENCY = "USD";

    private UsdSeatPrice() {}

    public static long toMinorUnits(BigDecimal price) {
        int cents = price.movePointRight(2).intValueExact();
        if (cents <= 0) throw new ArithmeticException("Price must be positive.");
        return cents;
    }
}
