package pk.pakrent.domain.billing.charges;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;
import pk.pakrent.domain.billing.ChargeContext;
import pk.pakrent.domain.billing.RentalCharge;

@Component
public class DriverCharge implements RentalCharge {
    private static final BigDecimal DAILY_RATE = new BigDecimal("4500");

    @Override
    public String code() {
        return "driverCharge";
    }

    @Override
    public BigDecimal calculate(ChargeContext context) {
        return context.withDriver() ? DAILY_RATE.multiply(BigDecimal.valueOf(context.rentalDays())) : BigDecimal.ZERO;
    }
}
