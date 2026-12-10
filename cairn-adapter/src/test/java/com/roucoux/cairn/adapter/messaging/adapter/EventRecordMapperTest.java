package com.roucoux.cairn.adapter.messaging.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.events.AssetClass;
import com.roucoux.cairn.events.EventMetadata;
import com.roucoux.cairn.events.RefreshCompletedEvent;
import com.roucoux.cairn.events.RefreshTrigger;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EventRecordMapperTest {

    private static final Instant OCCURRED_AT = Instant.parse("2026-10-25T09:30:00Z");

    private static final EventMetadata METADATA = EventMetadata.newBuilder()
            .setId(UUID.fromString("0b9d4e2a-7c1f-4a3b-8d5e-6f7a8b9c0d1e"))
            .setOccurredAt(OCCURRED_AT)
            .setSource("cairn-api")
            .build();

    @Test
    void mapsRefreshCompletedFields() {
        RefreshCompletedEvent record = EventRecordMapper.toRecord(
                new RefreshCompleted(
                        Set.of(com.roucoux.cairn.domain.model.AssetClass.ETF),
                        7,
                        1,
                        com.roucoux.cairn.domain.model.event.RefreshTrigger.MANUAL),
                METADATA);

        assertThat(record.getMetadata()).isEqualTo(METADATA);
        assertThat(record.getAssetClasses()).containsExactly(AssetClass.ETF);
        assertThat(record.getRefreshed()).isEqualTo(7);
        assertThat(record.getFailed()).isEqualTo(1);
        assertThat(record.getTrigger()).isEqualTo(RefreshTrigger.MANUAL);
    }

    @Test
    void mapsAnEmptyAssetClassSetToAnEmptyArray() {
        RefreshCompletedEvent record = EventRecordMapper.toRecord(
                new RefreshCompleted(Set.of(), 0, 0, com.roucoux.cairn.domain.model.event.RefreshTrigger.SCHEDULER),
                METADATA);

        assertThat(record.getAssetClasses()).isEmpty();
    }

    @Test
    void everyDomainEnumConstantHasAnAvroSymbol() {
        for (com.roucoux.cairn.domain.model.AssetClass constant : com.roucoux.cairn.domain.model.AssetClass.values()) {
            assertThat(AssetClass.valueOf(constant.name())).isNotNull();
        }
        for (com.roucoux.cairn.domain.model.event.RefreshTrigger constant :
                com.roucoux.cairn.domain.model.event.RefreshTrigger.values()) {
            assertThat(RefreshTrigger.valueOf(constant.name())).isNotNull();
        }
    }
}
