package pk.pakrent.domain.billing.charges;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;
import pk.pakrent.domain.billing.ChargeContext;
import pk.pakrent.domain.billing.RentalCharge;

@Component
public class FuelShortfallCharge implements RentalCharge {
    private static final BigDecimal RATE_PER_PERCENT = new BigDecimal("180");

    @Override
    public String code() {
        return "fuelCharge";
    }

    @Override
    public BigDecimal calculate(ChargeContext context) {
        return RATE_PER_PERCENT.multiply(BigDecimal.valueOf(context.fuelShortfallPercent()));
    }
}
