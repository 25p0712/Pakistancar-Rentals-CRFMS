package pk.pakrent.domain.billing.charges;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;
import pk.pakrent.domain.billing.ChargeContext;
import pk.pakrent.domain.billing.RentalCharge;

@Component
public class DamageCharge implements RentalCharge {
    @Override
    public String code() {
        return "damageCharge";
    }

    @Override
    public BigDecimal calculate(ChargeContext context) {
        return context.damageCharge();
    }
}
