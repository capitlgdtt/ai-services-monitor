package com.lintech.aiservicesmonitor.ingestion;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class PublishedTariffsTest {
    @Test
    void readsMonthlyFeeOnlyInsideTheProCard() {
        var catalog=PriceCatalog.subscription("""
                <article><h3>Other</h3>$19/month</article>
                <article><h3>PRO Account</h3><span>$9</span> <span>/month</span></article>
                """);
        assertEquals("month",catalog.tariffs().getFirst().unit());
        assertEquals(new BigDecimal("9"),catalog.tariffs().getFirst().amount());
    }

    @Test
    void directoryKeepsPublishedPerMillionBasisAndMissingOutput() {
        var json=new JsonMapper();
        var catalog=PriceCatalog.directory(json.readTree("""
                {"models":{"m":{"id":"m","cost":{"input":0},"description":"example"}}}
                """));
        var model=catalog.prices().getFirst();
        assertEquals(1000000,model.tokens());
        assertEquals(0,model.amount().signum());
        assertNull(model.outputAmount());
    }
}
