package com.lintech.aiservicesmonitor.processing;

import com.lintech.aiservicesmonitor.shared.ObservationTask;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
class ObservationStore {
    private final EntityManager database;

    ObservationStore(EntityManager database) {
        this.database = database;
    }

    @Transactional
    public void save(ObservationTask task) {
        int inserted = database.createNativeQuery("""
                INSERT INTO observation (task_id, service, observed_at, source, complete_catalog)
                VALUES (:id, :service, :observedAt, :source, :complete)
                ON CONFLICT (task_id) DO NOTHING
                """)
                .setParameter("id", task.taskId())
                .setParameter("service", task.service())
                .setParameter("observedAt", OffsetDateTime.ofInstant(task.observedAt(), ZoneOffset.UTC))
                .setParameter("source", task.source())
                .setParameter("complete", Boolean.TRUE.equals(task.completeCatalog()))
                .executeUpdate();
        if (inserted == 0) {
            return;
        }
        for (var model : task.models()) {
            var price = PriceNormalizer.normalize(model);
            database.createNativeQuery("""
                    INSERT INTO observation_model (task_id, model, currency, price_per_million_tokens, output_price_per_million_tokens, description)
                    VALUES (:id, :model, :currency, :amount, :output, :description)
                    """)
                    .setParameter("id", task.taskId())
                    .setParameter("model", price.model())
                    .setParameter("currency", price.currency())
                    .setParameter("amount", price.pricePerMillionTokens())
                    .setParameter("output", price.outputPricePerMillionTokens())
                    .setParameter("description", model.description())
                    .executeUpdate();
        }
        if (task.tariffs() == null) return;
        for (var tariff : task.tariffs()) {
            database.createNativeQuery("""
                    INSERT INTO observation_tariff(task_id,item,unit,currency,amount)
                    VALUES (:id,:item,:unit,:currency,:amount)
                    """).setParameter("id", task.taskId()).setParameter("item", tariff.item())
                    .setParameter("unit", tariff.unit()).setParameter("currency", tariff.currency())
                    .setParameter("amount", tariff.amount()).executeUpdate();
        }
    }
}
