package pk.pakrent.domain.billing.charges;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;
import pk.pakrent.domain.billing.ChargeContext;
import pk.pakrent.domain.billing.RentalCharge;

@Component
public class ExtraMileageCharge implements RentalCharge {
    private static final BigDecimal RATE_PER_KILOMETRE = new BigDecimal("25");

    @Override
    public String code() {
        return "mileageCharge";
    }

    @Override
    public BigDecimal calculate(ChargeContext context) {
        return RATE_PER_KILOMETRE.multiply(BigDecimal.valueOf(context.extraKilometres()));
    }
}
