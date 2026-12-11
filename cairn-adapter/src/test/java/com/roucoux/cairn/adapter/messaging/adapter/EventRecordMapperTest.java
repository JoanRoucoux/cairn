package com.roucoux.cairn.adapter.messaging.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.model.event.DayMoveAlert;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.events.AllTimeHighAlertEvent;
import com.roucoux.cairn.events.AssetClass;
import com.roucoux.cairn.events.DayMoveAlertEvent;
import com.roucoux.cairn.events.DrawdownAlertEvent;
import com.roucoux.cairn.events.EventMetadata;
import com.roucoux.cairn.events.PortfolioAdjustedEvent;
import com.roucoux.cairn.events.RefreshCompletedEvent;
import com.roucoux.cairn.events.RefreshTrigger;
import com.roucoux.cairn.events.ValuationRecordedEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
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
    void mapsValuationRecordedFields() {
        Instant at = Instant.parse("2026-10-25T09:30:00Z");

        ValuationRecordedEvent record = EventRecordMapper.toRecord(
                new ValuationRecorded(
                        at,
                        new BigDecimal("25950.12345"),
                        new BigDecimal("-120.5"),
                        Optional.of(new BigDecimal("0.0123456789"))),
                METADATA);

        assertThat(record.getMetadata()).isEqualTo(METADATA);
        assertThat(record.getAt()).isEqualTo(at);
        assertThat(record.getTotal()).isEqualTo(new BigDecimal("25950.1235"));
        assertThat(record.getDayChange()).isEqualTo(new BigDecimal("-120.5000"));
        assertThat(record.getDayChangeRatio()).isEqualTo(new BigDecimal("0.012346"));
    }

    @Test
    void mapsPortfolioAdjustedFields() {
        PortfolioAdjustedEvent record = EventRecordMapper.toRecord(
                new PortfolioAdjusted(OCCURRED_AT, new BigDecimal("12500.12345"), new BigDecimal("-2500.12345")),
                METADATA);

        assertThat(record.getMetadata()).isEqualTo(METADATA);
        assertThat(record.getAt()).isEqualTo(OCCURRED_AT);
        assertThat(record.getTotalBefore()).isEqualTo(new BigDecimal("12500.1235"));
        assertThat(record.getDelta()).isEqualTo(new BigDecimal("-2500.1235"));
    }

    @Test
    void mapsAnEmptyDayChangeRatioToNull() {
        ValuationRecordedEvent record = EventRecordMapper.toRecord(
                new ValuationRecorded(OCCURRED_AT, BigDecimal.TEN, BigDecimal.ZERO, Optional.empty()), METADATA);

        assertThat(record.getDayChangeRatio()).isNull();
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

    @Test
    void mapsDayMoveAlertFields() {
        DayMoveAlertEvent record = EventRecordMapper.toRecord(
                new DayMoveAlert(
                        OCCURRED_AT,
                        new BigDecimal("25950.12345"),
                        new BigDecimal("-1300.55555"),
                        new BigDecimal("-0.0476789"),
                        5),
                METADATA);

        assertThat(record.getMetadata()).isEqualTo(METADATA);
        assertThat(record.getAt()).isEqualTo(OCCURRED_AT);
        assertThat(record.getTotal()).isEqualTo(new BigDecimal("25950.1235"));
        assertThat(record.getDayChange()).isEqualTo(new BigDecimal("-1300.5556"));
        assertThat(record.getDayChangeRatio()).isEqualTo(new BigDecimal("-0.047679"));
        assertThat(record.getTierPercent()).isEqualTo(5);
    }

    @Test
    void mapsAllTimeHighAlertFields() {
        AllTimeHighAlertEvent record = EventRecordMapper.toRecord(
                new AllTimeHighAlert(OCCURRED_AT, new BigDecimal("30000.00005"), new BigDecimal("29000.5")), METADATA);

        assertThat(record.getMetadata()).isEqualTo(METADATA);
        assertThat(record.getAt()).isEqualTo(OCCURRED_AT);
        assertThat(record.getTotal()).isEqualTo(new BigDecimal("30000.0001"));
        assertThat(record.getPreviousPeak()).isEqualTo(new BigDecimal("29000.5000"));
    }

    @Test
    void mapsDrawdownAlertFields() {
        Instant peakAt = Instant.parse("2026-09-01T16:00:00Z");

        DrawdownAlertEvent record = EventRecordMapper.toRecord(
                new DrawdownAlert(
                        OCCURRED_AT,
                        new BigDecimal("27000.12345"),
                        new BigDecimal("30000.5"),
                        peakAt,
                        new BigDecimal("0.0999987"),
                        10),
                METADATA);

        assertThat(record.getMetadata()).isEqualTo(METADATA);
        assertThat(record.getAt()).isEqualTo(OCCURRED_AT);
        assertThat(record.getTotal()).isEqualTo(new BigDecimal("27000.1235"));
        assertThat(record.getPeak()).isEqualTo(new BigDecimal("30000.5000"));
        assertThat(record.getPeakAt()).isEqualTo(peakAt);
        assertThat(record.getDrawdownRatio()).isEqualTo(new BigDecimal("0.099999"));
        assertThat(record.getTierPercent()).isEqualTo(10);
    }
}
