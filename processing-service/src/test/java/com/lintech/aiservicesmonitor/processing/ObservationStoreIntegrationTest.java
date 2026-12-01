package com.lintech.aiservicesmonitor.processing;

import com.lintech.aiservicesmonitor.shared.ObservationTask;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.kafka.listener.auto-startup=false","spring.kafka.admin.auto-create=false"})
@Testcontainers
class ObservationStoreIntegrationTest {
    @Container static final PostgreSQLContainer<?> postgres=new PostgreSQLContainer<>("postgres:16");
    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",postgres::getJdbcUrl);
        registry.add("spring.datasource.username",postgres::getUsername);
        registry.add("spring.datasource.password",postgres::getPassword);
    }
    @Autowired ObservationStore store;
    @Autowired JdbcClient db;

    @Test
    void savesSubscriptionOnceAndRollsBackInvalidFee() {
        var fee=new ObservationTask.Tariff("pro","month","USD",BigDecimal.TEN);
        var task=new ObservationTask(UUID.randomUUID(),"example",Instant.EPOCH,"fixture",List.of(),false,List.of(fee));
        store.save(task);
        store.save(task);
        assertEquals(1,db.sql("SELECT count(*) FROM observation_tariff").query(Integer.class).single());
        var bad=new ObservationTask(UUID.randomUUID(),"example",Instant.EPOCH,"fixture",List.of(),false,List.of(fee,fee));
        assertThrows(RuntimeException.class,()->store.save(bad));
        assertEquals(1,db.sql("SELECT count(*) FROM observation").query(Integer.class).single());
    }
}
