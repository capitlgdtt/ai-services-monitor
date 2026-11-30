package com.lintech.aiservicesmonitor.ingestion;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class DeepInfraCatalogTest {
    @Test
    void convertsStandardTokenRatesAndRetainsModelsBilledInOtherUnits() {
        var catalog = PriceCatalog.deepInfra(new JsonMapper(), """
                [{"model_name":"A","pricing":{"type":"tokens","cents_per_input_token":0.000075,"cents_per_output_token":0}},
                 {"model_name":"B","pricing":{"type":"image_units","cents_per_image_unit":1}},
                 {"model_name":"Old","deprecated":1},{"model_name":"Private","private":true}]
                """, Instant.ofEpochSecond(2));
        assertEquals(2, catalog.prices().size());
        assertEquals(1, catalog.unpriced());
        assertEquals(0, new BigDecimal("0.00000075").compareTo(catalog.prices().getFirst().amount()));
        assertEquals(0, catalog.prices().getFirst().outputAmount().signum());
        assertNull(catalog.prices().getLast().amount());
    }
}
