package pk.pakrent.domain.billing;

import java.math.BigDecimal;

public record ChargeContext(
    BigDecimal dailyRate,
    long rentalDays,
    long lateHours,
    int fuelShortfallPercent,
    int extraKilometres,
    boolean withDriver,
    BigDecimal transferFee,
    BigDecimal damageCharge
) {
}
