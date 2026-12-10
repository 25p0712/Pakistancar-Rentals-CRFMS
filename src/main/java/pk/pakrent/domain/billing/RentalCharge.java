package pk.pakrent.domain.billing;

import java.math.BigDecimal;

public interface RentalCharge {
    String code();

    BigDecimal calculate(ChargeContext context);
}
