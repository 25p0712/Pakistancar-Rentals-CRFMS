package pk.pakrent.domain.billing.charges;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;
import pk.pakrent.domain.billing.ChargeContext;
import pk.pakrent.domain.billing.RentalCharge;

@Component
public class LateReturnCharge implements RentalCharge {
    private static final BigDecimal HOURLY_RATE = new BigDecimal("600");

    @Override
    public String code() {
        return "lateFine";
    }

    @Override
    public BigDecimal calculate(ChargeContext context) {
        return HOURLY_RATE.multiply(BigDecimal.valueOf(context.lateHours()));
    }
}
