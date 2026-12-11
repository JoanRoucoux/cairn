package com.roucoux.cairn.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.Allocation;
import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.HistoryMode;
import com.roucoux.cairn.domain.model.HistoryPoint;
import com.roucoux.cairn.domain.model.Holding;
import com.roucoux.cairn.domain.model.Instrument;
import com.roucoux.cairn.domain.model.IntradayPoint;
import com.roucoux.cairn.domain.model.IntradayValuation;
import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.Snapshot;
import com.roucoux.cairn.domain.port.in.GetHistoryUseCase;
import com.roucoux.cairn.domain.port.in.GetIntradayHistoryUseCase;
import com.roucoux.cairn.domain.port.out.LoadHoldingsPort;
import com.roucoux.cairn.domain.port.out.LoadInstrumentsPort;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.LoadSnapshotsPort;
import com.roucoux.cairn.domain.port.out.LoadValuationsPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class HistoryDomainConfigTest {

    private static final UUID CASH_ID = UUID.randomUUID();
    private static final Instrument EUROS =
            new Instrument(CASH_ID, "Euros", null, "EUR", AssetClass.CASH, PriceSource.MANUAL, "EUR", null);

    @Test
    void wiresTheServiceSoACashHoldingCountsAtParInTheConstantMixHistory() {
        LoadHoldingsPort loadHoldings = new LoadHoldingsPort() {
            @Override
            public List<Holding> findAll() {
                return List.of(new Holding(
                        UUID.randomUUID(), UUID.randomUUID(), CASH_ID, new BigDecimal("1000"), null, Instant.EPOCH));
            }

            @Override
            public Optional<Holding> findById(UUID id) {
                return Optional.empty();
            }

            @Override
            public Optional<Holding> findByAccountAndInstrument(UUID accountId, UUID instrumentId) {
                return Optional.empty();
            }

            @Override
            public List<Holding> findByInstrument(UUID instrumentId) {
                return List.of();
            }

            @Override
            public List<Holding> findByAccount(UUID accountId) {
                return List.of();
            }
        };
        LoadInstrumentsPort loadInstruments = new LoadInstrumentsPort() {
            @Override
            public List<Instrument> findAll() {
                return List.of(EUROS);
            }

            @Override
            public Optional<Instrument> findById(UUID id) {
                return EUROS.id().equals(id) ? Optional.of(EUROS) : Optional.empty();
            }

            @Override
            public List<Instrument> findRefreshable(Set<AssetClass> assetClasses) {
                return List.of();
            }
        };
        LoadQuotesPort loadQuotes = new LoadQuotesPort() {

            @Override
            public Map<UUID, List<Quote>> findLatestTwo(Set<UUID> instrumentIds) {
                return Map.of();
            }

            @Override
            public List<Quote> findBetween(UUID instrumentId, LocalDate from, LocalDate to) {
                return List.of();
            }

            @Override
            public Map<UUID, List<Quote>> findBetweenForAll(Set<UUID> instrumentIds, LocalDate from, LocalDate to) {
                return Map.of();
            }

            @Override
            public Map<UUID, Quote> findLatestOnOrBefore(Set<UUID> instrumentIds, LocalDate day) {
                return Map.of();
            }

            @Override
            public Map<UUID, LocalDate> findFirstQuoteDates(Set<UUID> instrumentIds) {
                return Map.of();
            }
        };
        LoadSnapshotsPort loadSnapshots = new LoadSnapshotsPort() {
            @Override
            public List<Snapshot> findBetween(LocalDate from, LocalDate to) {
                return List.of();
            }

            @Override
            public Optional<Snapshot> findHighest() {
                return Optional.empty();
            }
        };

        GetHistoryUseCase useCase =
                new HistoryDomainConfig().historyService(loadHoldings, loadInstruments, loadQuotes, loadSnapshots);
        List<HistoryPoint> series =
                useCase.history(HistoryMode.CONSTANT_MIX, LocalDate.of(2026, 9, 22), LocalDate.of(2026, 9, 23));

        assertThat(series)
                .extracting(HistoryPoint::totalEur)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("1000"), new BigDecimal("1000"));
    }

    @Test
    void wiresTheIntradayHistoryServiceSoAPastDayReturnsItsRecordedPoints() {
        ZoneId paris = ZoneId.of("Europe/Paris");
        LocalDate pastDay = LocalDate.of(2026, 9, 20);
        Instant recordedAt = pastDay.atStartOfDay(paris).plusHours(10).toInstant();
        Portfolio portfolio = new Portfolio(
                Money.eur(new BigDecimal("110000")),
                Money.eur(new BigDecimal("2000")),
                Optional.empty(),
                List.<Allocation>of(),
                List.<Allocation>of(),
                List.of(),
                0,
                0,
                0);
        Clock clock = Clock.fixed(pastDay.plusDays(4).atStartOfDay(paris).toInstant(), paris);
        LoadValuationsPort loadValuations = new LoadValuationsPort() {
            @Override
            public List<IntradayValuation> findBetween(Instant from, Instant to) {
                return List.of(new IntradayValuation(recordedAt, new BigDecimal("108500")));
            }

            @Override
            public Optional<IntradayValuation> findHighestBefore(Instant before) {
                return Optional.empty();
            }
        };

        GetIntradayHistoryUseCase useCase =
                new HistoryDomainConfig().intradayHistoryService(() -> portfolio, loadValuations, clock);
        List<IntradayPoint> points = useCase.intraday(pastDay, paris).points();

        assertThat(points).containsExactly(new IntradayPoint(recordedAt, new BigDecimal("108500")));
    }
}
