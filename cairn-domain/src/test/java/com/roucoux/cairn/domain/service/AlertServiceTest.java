package com.roucoux.cairn.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.AlertState;
import com.roucoux.cairn.domain.model.IntradayValuation;
import com.roucoux.cairn.domain.model.Snapshot;
import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.model.event.DayMoveAlert;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.out.AlertStatePort;
import com.roucoux.cairn.domain.port.out.LoadSnapshotsPort;
import com.roucoux.cairn.domain.port.out.LoadValuationsPort;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AlertServiceTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final Instant T0 = Instant.parse("2026-03-10T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    private final List<String> journal = new ArrayList<>();
    private final List<DomainEvent> published = new ArrayList<>();
    private AlertState state;
    private Optional<Snapshot> highestSnapshot = Optional.empty();
    private Optional<IntradayValuation> highestValuation = Optional.empty();
    private Instant highestBeforeArgument;

    private final AlertStatePort statePort = new AlertStatePort() {
        @Override
        public Optional<AlertState> load() {
            return Optional.ofNullable(state);
        }

        @Override
        public void save(AlertState newState) {
            journal.add("save");
            state = newState;
        }
    };

    private final LoadSnapshotsPort snapshots = new LoadSnapshotsPort() {
        @Override
        public List<Snapshot> findBetween(LocalDate from, LocalDate to) {
            return List.of();
        }

        @Override
        public Optional<Snapshot> findHighest() {
            return highestSnapshot;
        }
    };

    private final LoadValuationsPort valuations = new LoadValuationsPort() {
        @Override
        public List<IntradayValuation> findBetween(Instant from, Instant to) {
            return List.of();
        }

        @Override
        public Optional<IntradayValuation> findHighestBefore(Instant before) {
            highestBeforeArgument = before;
            return highestValuation;
        }
    };

    private final PublishEventPort publisher = event -> {
        journal.add("publish");
        published.add(event);
    };

    private final AlertService service = new AlertService(statePort, snapshots, valuations, publisher, PARIS);

    private static AlertState seeded(BigDecimal peak, LocalDate day) {
        return new AlertState(
                T0.minus(1, ChronoUnit.HOURS), peak, T0.minus(2, ChronoUnit.DAYS), 0, null, day, 0, 0, null);
    }

    private static AlertState seededOn(LocalDate day) {
        return new AlertState(
                day.atStartOfDay(PARIS).toInstant(), new BigDecimal("100000"), T0, 0, null, day, 0, 0, null);
    }

    private static ValuationRecorded event(Instant at, String total, String ratio) {
        BigDecimal ratioValue = ratio == null ? null : new BigDecimal(ratio);
        BigDecimal change = ratioValue == null ? BigDecimal.ZERO : new BigDecimal(total).multiply(ratioValue);
        return new ValuationRecorded(at, new BigDecimal(total), change, Optional.ofNullable(ratioValue));
    }

    private static PortfolioAdjusted adjustment(int minute, String totalBefore, String delta) {
        return new PortfolioAdjusted(minutes(minute), new BigDecimal(totalBefore), new BigDecimal(delta));
    }

    private static Instant minutes(int n) {
        return T0.plus(n, ChronoUnit.MINUTES);
    }

    private void withState() {
        state = seeded(new BigDecimal("100000"), TODAY);
    }

    @Test
    void anAdjustmentShiftsThePeakKeepingItsDate() {
        withState();
        Instant peakAt = state.peakAt();

        service.adjust(adjustment(5, "100000", "3000"));

        assertThat(state.peak()).isEqualByComparingTo("103000");
        assertThat(state.peakAt()).isEqualTo(peakAt);
        assertThat(state.lastAdjustedAt()).isEqualTo(minutes(5));
    }

    @Test
    void aRedeliveredAdjustmentIsIgnored() {
        withState();
        service.adjust(adjustment(5, "100000", "3000"));
        journal.clear();

        service.adjust(adjustment(5, "100000", "3000"));
        service.adjust(adjustment(4, "103000", "500"));

        assertThat(journal).isEmpty();
        assertThat(state.peak()).isEqualByComparingTo("103000");
    }

    @Test
    void anAdjustmentBeforeAnyStateIsIgnored() {
        service.adjust(adjustment(5, "100000", "3000"));

        assertThat(state).isNull();
        assertThat(journal).isEmpty();
    }

    @Test
    void aDepositNoLongerFiresAnAllTimeHigh() {
        withState();

        service.adjust(adjustment(5, "100000", "3000"));
        service.evaluate(event(minutes(15), "102500", null));

        assertThat(published).isEmpty();
    }

    @Test
    void aWithdrawalNoLongerFiresADrawdown() {
        withState();

        service.adjust(adjustment(5, "100000", "-8000"));
        service.evaluate(event(minutes(15), "92000", null));

        assertThat(published).isEmpty();
    }

    @Test
    void aWithdrawalDuringADrawdownKeepsTheDrawdownRatio() {
        withState();

        service.adjust(adjustment(5, "97000", "-40000"));
        service.evaluate(event(minutes(15), "57000", null));

        assertThat(published).isEmpty();
        assertThat(state.peak()).isEqualTo(new BigDecimal("58762.8866"));
        assertThat(state.drawdownTier()).isZero();
    }

    @Test
    void aZeroTotalBeforeFallsBackToAddingTheDelta() {
        withState();

        service.adjust(adjustment(5, "0", "500"));

        assertThat(state.peak()).isEqualByComparingTo("100500");
    }

    @Test
    void anAdjustmentSendsNothingAndLeavesTheTiers() {
        state = new AlertState(
                T0.minus(1, ChronoUnit.HOURS),
                new BigDecimal("100000"),
                T0.minus(2, ChronoUnit.DAYS),
                2,
                TODAY,
                TODAY,
                1,
                3,
                null);

        service.adjust(adjustment(5, "100000", "1000"));

        assertThat(published).isEmpty();
        assertThat(state.lastEvaluatedAt()).isEqualTo(T0.minus(1, ChronoUnit.HOURS));
        assertThat(state.drawdownTier()).isEqualTo(2);
        assertThat(state.recordNotifiedOn()).isEqualTo(TODAY);
        assertThat(state.day()).isEqualTo(TODAY);
        assertThat(state.dayUpTier()).isEqualTo(1);
        assertThat(state.dayDownTier()).isEqualTo(3);
    }

    @Test
    void aNonPositivePeakSkipsTheDrawdown() {
        withState();
        service.adjust(adjustment(5, "100000", "-100000"));

        service.evaluate(event(minutes(15), "-500", null));

        assertThat(published).isEmpty();
        assertThat(state.drawdownTier()).isZero();
    }

    @Test
    void aDayMoveBelowTheFirstTierFiresNothing() {
        withState();

        service.evaluate(event(minutes(15), "99000", "-0.0199"));

        assertThat(published).isEmpty();
    }

    @Test
    void aDayMoveOfExactlyTwoPercentDownFiresTierTwo() {
        withState();

        service.evaluate(event(minutes(15), "99000", "-0.020000"));

        assertThat(published).hasSize(1);
        DayMoveAlert alert = (DayMoveAlert) published.getFirst();
        assertThat(alert.tierPercent()).isEqualTo(2);
        assertThat(alert.dayChangeRatio()).isEqualByComparingTo("-0.020000");
    }

    @Test
    void aDayMoveCrossingTwoPercentDownFiresOneAlert() {
        withState();

        service.evaluate(event(minutes(15), "99000", "-0.021"));

        assertThat(published).hasSize(1);
        DayMoveAlert alert = (DayMoveAlert) published.getFirst();
        assertThat(alert.tierPercent()).isEqualTo(2);
        assertThat(alert.dayChangeRatio()).isEqualByComparingTo("-0.021");
        assertThat(alert.total()).isEqualByComparingTo("99000");
        assertThat(state.dayDownTier()).isEqualTo(1);
        assertThat(state.dayUpTier()).isZero();
    }

    @Test
    void aJumpOverSeveralTiersFiresOnlyTheHighest() {
        withState();

        service.evaluate(event(minutes(15), "99000", "0.045"));

        assertThat(published).hasSize(1);
        assertThat(((DayMoveAlert) published.getFirst()).tierPercent()).isEqualTo(4);
        assertThat(state.dayUpTier()).isEqualTo(2);
    }

    @Test
    void theSameTierIsNotFiredTwiceTheSameDay() {
        withState();

        service.evaluate(event(minutes(15), "99000", "-0.022"));
        service.evaluate(event(minutes(30), "99000", "-0.025"));
        service.evaluate(event(minutes(45), "99000", "-0.019"));
        service.evaluate(event(minutes(60), "99000", "-0.023"));

        assertThat(published).hasSize(1);
    }

    @Test
    void upAndDownTiersAreIndependent() {
        withState();

        service.evaluate(event(minutes(15), "99000", "0.021"));
        service.evaluate(event(minutes(30), "99000", "-0.021"));

        assertThat(published).hasSize(2);
        DayMoveAlert up = (DayMoveAlert) published.get(0);
        DayMoveAlert down = (DayMoveAlert) published.get(1);
        assertThat(up.dayChangeRatio().signum()).isPositive();
        assertThat(up.tierPercent()).isEqualTo(2);
        assertThat(down.dayChangeRatio().signum()).isNegative();
        assertThat(down.tierPercent()).isEqualTo(2);
    }

    @Test
    void theDayTiersResetAtMidnightParisInWinter() {
        state = seededOn(LocalDate.of(2026, 1, 15));

        service.evaluate(event(Instant.parse("2026-01-15T22:59:00Z"), "99000", "-0.021"));
        service.evaluate(event(Instant.parse("2026-01-15T23:01:00Z"), "99000", "-0.021"));

        assertThat(published).hasSize(2);
        assertThat(state.day()).isEqualTo(LocalDate.of(2026, 1, 16));
    }

    @Test
    void theDayTiersResetAtMidnightParisInSummer() {
        state = seededOn(LocalDate.of(2026, 7, 15));

        service.evaluate(event(Instant.parse("2026-07-15T21:59:00Z"), "99000", "-0.021"));
        service.evaluate(event(Instant.parse("2026-07-15T22:01:00Z"), "99000", "-0.021"));

        assertThat(published).hasSize(2);
        assertThat(state.day()).isEqualTo(LocalDate.of(2026, 7, 16));
    }

    @Test
    void anAbsentDayRatioFiresNoDayMove() {
        withState();

        service.evaluate(event(minutes(15), "99000", null));

        assertThat(published).isEmpty();
        assertThat(state.lastEvaluatedAt()).isEqualTo(minutes(15));
    }

    @Test
    void aNewPeakFiresOneAllTimeHighWithThePreviousPeak() {
        withState();

        service.evaluate(event(minutes(15), "101000", null));

        assertThat(published).hasSize(1);
        AllTimeHighAlert alert = (AllTimeHighAlert) published.getFirst();
        assertThat(alert.previousPeak()).isEqualByComparingTo("100000");
        assertThat(alert.total()).isEqualByComparingTo("101000");
        assertThat(state.peak()).isEqualByComparingTo("101000");
        assertThat(state.peakAt()).isEqualTo(minutes(15));
        assertThat(state.recordNotifiedOn()).isEqualTo(TODAY);
    }

    @Test
    void aSecondPeakTheSameParisDayIsSilentButMovesThePeak() {
        withState();

        service.evaluate(event(minutes(15), "101000", null));
        service.evaluate(event(minutes(30), "102000", null));

        assertThat(published).hasSize(1);
        assertThat(state.peak()).isEqualByComparingTo("102000");
        assertThat(state.peakAt()).isEqualTo(minutes(30));
    }

    @Test
    void aPeakTheNextParisDayFiresAgain() {
        withState();

        service.evaluate(event(minutes(15), "101000", null));
        service.evaluate(event(minutes(15).plus(1, ChronoUnit.DAYS), "102000", null));

        assertThat(published).hasSize(2);
        assertThat(((AllTimeHighAlert) published.get(1)).previousPeak()).isEqualByComparingTo("101000");
    }

    @Test
    void aNewPeakResetsTheDrawdownTier() {
        withState();

        service.evaluate(event(minutes(15), "94900", null));
        assertThat(state.drawdownTier()).isEqualTo(1);
        service.evaluate(event(minutes(30), "101000", null));

        assertThat(state.drawdownTier()).isZero();
        service.evaluate(event(minutes(45), "95900", null));
        assertThat(published).hasSize(3);
        assertThat(published.getLast()).isInstanceOf(DrawdownAlert.class);
    }

    @Test
    void aDrawdownOfFivePercentFiresOnce() {
        withState();

        service.evaluate(event(minutes(15), "94900", null));

        assertThat(published).hasSize(1);
        DrawdownAlert alert = (DrawdownAlert) published.getFirst();
        assertThat(alert.tierPercent()).isEqualTo(5);
        assertThat(alert.drawdownRatio()).isEqualByComparingTo("0.051");
        assertThat(alert.peak()).isEqualByComparingTo("100000");
        assertThat(alert.peakAt()).isEqualTo(T0.minus(2, ChronoUnit.DAYS));
        assertThat(alert.total()).isEqualByComparingTo("94900");
    }

    @Test
    void aPartialRecoveryDoesNotReArmTheDrawdown() {
        withState();

        service.evaluate(event(minutes(15), "95000", null));
        service.evaluate(event(minutes(30), "98000", null));
        service.evaluate(event(minutes(45), "94900", null));

        assertThat(published).hasSize(1);
    }

    @Test
    void aDeeperDrawdownFiresTheNextTier() {
        withState();

        service.evaluate(event(minutes(15), "95000", null));
        service.evaluate(event(minutes(30), "89800", null));

        assertThat(published).hasSize(2);
        assertThat(((DrawdownAlert) published.getLast()).tierPercent()).isEqualTo(10);
    }

    @Test
    void aDayMoveAndADrawdownCanFireTogether() {
        withState();

        service.evaluate(event(minutes(15), "94000", "-0.03"));

        assertThat(published).hasSize(2);
        assertThat(published).hasAtLeastOneElementOfType(DayMoveAlert.class);
        assertThat(published).hasAtLeastOneElementOfType(DrawdownAlert.class);
    }

    @Test
    void aStaleOrEqualEventIsIgnored() {
        state = seeded(new BigDecimal("100000"), TODAY);
        AlertState before = state;

        service.evaluate(event(before.lastEvaluatedAt(), "90000", "-0.05"));
        service.evaluate(event(before.lastEvaluatedAt().minusSeconds(60), "90000", "-0.05"));

        assertThat(published).isEmpty();
        assertThat(state).isSameAs(before);
        assertThat(journal).isEmpty();
    }

    @Test
    void stateIsSavedBeforeAlertsArePublished() {
        withState();

        service.evaluate(event(minutes(15), "94000", "-0.03"));

        assertThat(journal).containsExactly("save", "publish", "publish");
    }

    @Test
    void withoutStateThePeakIsSeededFromTheHighestSnapshotOrEarlierValuation() {
        Instant valuationAt = Instant.parse("2026-03-05T10:00:00Z");
        highestSnapshot = Optional.of(snapshot("100000"));
        highestValuation = Optional.of(new IntradayValuation(valuationAt, new BigDecimal("101000")));

        service.evaluate(event(minutes(15), "100500", null));

        assertThat(state.peak()).isEqualByComparingTo("101000");
        assertThat(state.peakAt()).isEqualTo(valuationAt);
        assertThat(published).isEmpty();

        state = null;
        highestSnapshot = Optional.of(snapshot("102000"));

        service.evaluate(event(minutes(30), "100500", null));

        assertThat(state.peak()).isEqualByComparingTo("102000");
        assertThat(state.peakAt()).isEqualTo(Instant.parse("2026-03-01T23:00:00Z"));
    }

    @Test
    void seedingIgnoresTheEventsOwnValuation() {
        service.evaluate(event(minutes(15), "100500", null));

        assertThat(highestBeforeArgument).isEqualTo(minutes(15));
    }

    @Test
    void withoutAnyHistoryTheEventsOwnTotalIsThePeakAndNothingFires() {
        service.evaluate(event(minutes(15), "100500", null));

        assertThat(published).isEmpty();
        assertThat(state.peak()).isEqualByComparingTo("100500");
        assertThat(state.peakAt()).isEqualTo(minutes(15));
        assertThat(state.lastEvaluatedAt()).isEqualTo(minutes(15));
    }

    @Test
    void seedingDuringASlideSetsTheTiersSilently() {
        highestSnapshot = Optional.of(snapshot("100000"));

        service.evaluate(event(minutes(15), "93000", "-0.031"));

        assertThat(published).isEmpty();
        assertThat(state.drawdownTier()).isEqualTo(1);
        assertThat(state.dayDownTier()).isEqualTo(1);
        assertThat(state.dayUpTier()).isZero();
        assertThat(state.day()).isEqualTo(TODAY);
    }

    @Test
    void seedingStillFiresAGenuineRecord() {
        highestSnapshot = Optional.of(snapshot("100000"));

        service.evaluate(event(minutes(15), "100500", null));

        assertThat(published).hasSize(1);
        AllTimeHighAlert alert = (AllTimeHighAlert) published.getFirst();
        assertThat(alert.previousPeak()).isEqualByComparingTo("100000");
        assertThat(state.peak()).isEqualByComparingTo("100500");
    }

    private static Snapshot snapshot(String total) {
        return new Snapshot(LocalDate.of(2026, 3, 2), new BigDecimal(total), Map.of(), Map.of());
    }
}
