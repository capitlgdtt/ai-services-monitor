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

    @Test
    void convertsAudioDurationRatesWithoutIncludingVideoOrMissingPrices() {
        var catalog = PriceCatalog.deepInfra(new JsonMapper(), """
                [{"model_name":"Whisper","type":"automatic-speech-recognition","pricing":{"type":"input_length","cents_per_input_sec":0.00075}},
                 {"model_name":"Music","type":"text-to-music","pricing":{"type":"output_length","cents_per_output_sec":0.1}},
                 {"model_name":"Video","type":"text-to-video","pricing":{"type":"output_length","cents_per_output_sec":1}},
                 {"model_name":"Unknown","type":"automatic-speech-recognition","pricing":{"type":"input_length"}}]
                """, Instant.EPOCH);
        assertEquals(2, catalog.tariffs().size());
        assertEquals("audio_input_minute", catalog.tariffs().getFirst().unit());
        assertEquals(0, new BigDecimal("0.00045").compareTo(catalog.tariffs().getFirst().amount()));
        assertEquals("audio_output_minute", catalog.tariffs().getLast().unit());
        assertEquals(0, new BigDecimal("0.06").compareTo(catalog.tariffs().getLast().amount()));
    }
}
