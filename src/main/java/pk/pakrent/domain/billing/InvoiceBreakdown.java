package pk.pakrent.domain.billing;

import java.math.BigDecimal;
import java.util.Map;

public record InvoiceBreakdown(
    BigDecimal rent,
    BigDecimal driverCharge,
    BigDecimal lateFine,
    BigDecimal fuelCharge,
    BigDecimal mileageCharge,
    BigDecimal transferFee,
    BigDecimal damageCharge,
    BigDecimal total,
    BigDecimal deposit,
    BigDecimal refund,
    BigDecimal balanceDue
) {
    public Map<String, Object> asResponse(long bookingId) {
        return Map.ofEntries(
            Map.entry("bookingId", bookingId),
            Map.entry("rent", rent),
            Map.entry("driverCharge", driverCharge),
            Map.entry("lateFine", lateFine),
            Map.entry("fuelCharge", fuelCharge),
            Map.entry("extraMileage", mileageCharge),
            Map.entry("transferFee", transferFee),
            Map.entry("damageCharge", damageCharge),
            Map.entry("total", total),
            Map.entry("deposit", deposit),
            Map.entry("refund", refund),
            Map.entry("balanceDue", balanceDue)
        );
    }
}
