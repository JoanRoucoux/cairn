package com.roucoux.cairn.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.avro.io.BinaryDecoder;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificDatumReader;
import org.apache.avro.specific.SpecificDatumWriter;
import org.apache.avro.specific.SpecificRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class EventRecordsRoundTripTest {

    private static final EventMetadata METADATA = EventMetadata.newBuilder()
            .setId(UUID.fromString("22222222-2222-2222-2222-222222222222"))
            .setOccurredAt(Instant.parse("2026-09-24T10:15:30.123Z"))
            .setSource("northwind")
            .build();

    @BeforeAll
    static void trustTheEventClasses() {
        TrustedEventClasses.register();
    }

    @Test
    void aRefreshCompletedEventWithNoAssetClassSurvivesBinaryEncoding() throws IOException {
        RefreshCompletedEvent event = RefreshCompletedEvent.newBuilder()
                .setMetadata(METADATA)
                .setAssetClasses(List.of())
                .setRefreshed(3)
                .setFailed(1)
                .setTrigger(RefreshTrigger.SCHEDULER)
                .build();

        assertThat(roundTrip(event, RefreshCompletedEvent.class)).isEqualTo(event);
    }

    @Test
    void aPortfolioAdjustedEventSurvivesBinaryEncoding() throws IOException {
        PortfolioAdjustedEvent event = PortfolioAdjustedEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(Instant.parse("2026-09-24T10:15:30.123Z"))
                .setTotalBefore(new BigDecimal("12500.0000"))
                .setDelta(new BigDecimal("-2500.0000"))
                .build();

        assertThat(roundTrip(event, PortfolioAdjustedEvent.class)).isEqualTo(event);
    }

    @Test
    void aValuationRecordedEventWithARatioSurvivesBinaryEncoding() throws IOException {
        ValuationRecordedEvent event = ValuationRecordedEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(Instant.parse("2026-09-24T10:15:30.123Z"))
                .setTotal(new BigDecimal("125000.5000"))
                .setDayChange(new BigDecimal("-312.2500"))
                .setDayChangeRatio(new BigDecimal("-0.002492"))
                .build();

        assertThat(roundTrip(event, ValuationRecordedEvent.class)).isEqualTo(event);
    }

    @Test
    void aValuationRecordedEventWithoutARatioSurvivesBinaryEncoding() throws IOException {
        ValuationRecordedEvent event = ValuationRecordedEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(Instant.parse("2026-09-24T10:15:30.123Z"))
                .setTotal(new BigDecimal("0.0000"))
                .setDayChange(new BigDecimal("0.0000"))
                .setDayChangeRatio(null)
                .build();

        ValuationRecordedEvent decoded = roundTrip(event, ValuationRecordedEvent.class);

        assertThat(decoded).isEqualTo(event);
        assertThat(decoded.getDayChangeRatio()).isNull();
    }

    @Test
    void aDayMoveAlertEventSurvivesBinaryEncoding() throws IOException {
        DayMoveAlertEvent event = DayMoveAlertEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(Instant.parse("2026-09-24T10:15:30.123Z"))
                .setTotal(new BigDecimal("125000.5000"))
                .setDayChange(new BigDecimal("2600.0000"))
                .setDayChangeRatio(new BigDecimal("0.021245"))
                .setTierPercent(2)
                .build();

        assertThat(roundTrip(event, DayMoveAlertEvent.class)).isEqualTo(event);
    }

    @Test
    void anAllTimeHighAlertEventSurvivesBinaryEncoding() throws IOException {
        AllTimeHighAlertEvent event = AllTimeHighAlertEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(Instant.parse("2026-09-24T10:15:30.123Z"))
                .setTotal(new BigDecimal("130000.0000"))
                .setPreviousPeak(new BigDecimal("129500.2500"))
                .build();

        assertThat(roundTrip(event, AllTimeHighAlertEvent.class)).isEqualTo(event);
    }

    @Test
    void aDrawdownAlertEventSurvivesBinaryEncoding() throws IOException {
        DrawdownAlertEvent event = DrawdownAlertEvent.newBuilder()
                .setMetadata(METADATA)
                .setAt(Instant.parse("2026-09-24T10:15:30.123Z"))
                .setTotal(new BigDecimal("110000.0000"))
                .setPeak(new BigDecimal("130000.0000"))
                .setPeakAt(Instant.parse("2026-08-01T08:00:00.000Z"))
                .setDrawdownRatio(new BigDecimal("0.153846"))
                .setTierPercent(15)
                .build();

        assertThat(roundTrip(event, DrawdownAlertEvent.class)).isEqualTo(event);
    }

    private static <T extends SpecificRecord> T roundTrip(T event, Class<T> type) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
        new SpecificDatumWriter<T>(type).write(event, encoder);
        encoder.flush();
        BinaryDecoder decoder = DecoderFactory.get().binaryDecoder(out.toByteArray(), null);
        return new SpecificDatumReader<T>(type).read(null, decoder);
    }
}
