package pk.pakrent.domain.billing;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record BillingFacts(
    BigDecimal dailyRate,
    LocalDateTime startsAt,
    LocalDateTime scheduledEnd,
    LocalDateTime actualEnd,
    int pickupFuelPercent,
    int returnFuelPercent,
    int pickupOdometer,
    int returnOdometer,
    boolean withDriver,
    BigDecimal transferFee,
    BigDecimal damageCharge,
    BigDecimal deposit
) {
}
