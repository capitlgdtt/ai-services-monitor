package com.lintech.aiservicesmonitor.analytics;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;

class ValuationTest {
    @Test
    void appliesNominalAndKeepsMissingPricesMissing() {
        var date = LocalDate.of(2026, 11, 30);
        var quote = ExchangeRates.parse(date, "fixture", """
                <ValCurs Date="28.11.2026"><Valute><CharCode>USD</CharCode>
                <Nominal>10</Nominal><Value>822,732</Value></Valute></ValCurs>
                """);
        assertEquals(date.minusDays(2), quote.effectiveDate());
        assertEquals(new BigDecimal("82.27320000"), quote.convert(BigDecimal.ONE,"USD","RUB"));
        assertEquals(new BigDecimal("1.00000000"), quote.convert(quote.rubPerUsd(),"RUB","USD"));
        assertNull(quote.convert(null, null, "RUB"));
    }
}
