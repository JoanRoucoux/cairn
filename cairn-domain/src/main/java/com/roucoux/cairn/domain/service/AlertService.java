package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.AlertState;
import com.roucoux.cairn.domain.model.IntradayValuation;
import com.roucoux.cairn.domain.model.Snapshot;
import com.roucoux.cairn.domain.model.event.Alert;
import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.model.event.DayMoveAlert;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.domain.port.in.AdjustPeakUseCase;
import com.roucoux.cairn.domain.port.in.EvaluateAlertsUseCase;
import com.roucoux.cairn.domain.port.out.AlertStatePort;
import com.roucoux.cairn.domain.port.out.LoadSnapshotsPort;
import com.roucoux.cairn.domain.port.out.LoadValuationsPort;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class AlertService implements EvaluateAlertsUseCase, AdjustPeakUseCase {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal DAY_TIER_PERCENT = BigDecimal.valueOf(2);
    private static final BigDecimal DRAWDOWN_TIER_PERCENT = BigDecimal.valueOf(5);
    private static final int RATIO_SCALE = 6;

    private final AlertStatePort alertState;
    private final LoadSnapshotsPort loadSnapshots;
    private final LoadValuationsPort loadValuations;
    private final PublishEventPort publishEvent;
    private final ZoneId zone;

    public AlertService(
            AlertStatePort alertState,
            LoadSnapshotsPort loadSnapshots,
            LoadValuationsPort loadValuations,
            PublishEventPort publishEvent,
            ZoneId zone) {
        this.alertState = alertState;
        this.loadSnapshots = loadSnapshots;
        this.loadValuations = loadValuations;
        this.publishEvent = publishEvent;
        this.zone = zone;
    }

    @Override
    public void evaluate(ValuationRecorded valuation) {
        Optional<AlertState> current = alertState.load();
        if (current.isPresent() && !valuation.at().isAfter(current.get().lastEvaluatedAt())) {
            return;
        }
        LocalDate today = valuation.at().atZone(zone).toLocalDate();
        List<Alert> alerts = new ArrayList<>();
        AlertState next;
        if (current.isPresent()) {
            next = dayStep(current.get(), valuation, today, alerts);
            next = allTimeHighStep(next, valuation, today, alerts);
            next = drawdownStep(next, valuation, alerts);
        } else {
            next = allTimeHighStep(seed(valuation, today), valuation, today, alerts);
        }
        alertState.save(next);
        alerts.forEach(publishEvent::publish);
    }

    @Override
    public void adjust(PortfolioAdjusted adjustment) {
        Optional<AlertState> current = alertState.load();
        if (current.isEmpty()) {
            return;
        }
        AlertState state = current.get();
        if (state.lastAdjustedAt() != null && !adjustment.at().isAfter(state.lastAdjustedAt())) {
            return;
        }
        alertState.save(new AlertState(
                state.lastEvaluatedAt(),
                shiftedPeak(state.peak(), adjustment),
                state.peakAt(),
                state.drawdownTier(),
                state.recordNotifiedOn(),
                state.day(),
                state.dayUpTier(),
                state.dayDownTier(),
                adjustment.at()));
    }

    private static BigDecimal shiftedPeak(BigDecimal peak, PortfolioAdjusted adjustment) {
        if (adjustment.totalBefore().signum() > 0) {
            return peak.multiply(adjustment.totalBefore().add(adjustment.delta()))
                    .divide(adjustment.totalBefore(), 4, RoundingMode.HALF_UP);
        }
        return peak.add(adjustment.delta()).setScale(4, RoundingMode.HALF_UP);
    }

    private AlertState seed(ValuationRecorded valuation, LocalDate today) {
        BigDecimal peak = valuation.total();
        Instant peakAt = valuation.at();
        Optional<Snapshot> snapshot = loadSnapshots.findHighest();
        Optional<IntradayValuation> earlier = loadValuations.findHighestBefore(valuation.at());
        boolean seeded = false;
        if (snapshot.isPresent()) {
            peak = snapshot.get().totalEur();
            peakAt = snapshot.get().date().atStartOfDay(zone).toInstant();
            seeded = true;
        }
        if (earlier.isPresent() && (!seeded || earlier.get().totalEur().compareTo(peak) > 0)) {
            peak = earlier.get().totalEur();
            peakAt = earlier.get().at();
        }
        int upTier = 0;
        int downTier = 0;
        if (valuation.dayChangeRatio().isPresent()) {
            BigDecimal ratio = valuation.dayChangeRatio().get();
            int tier = floorTier(ratio.abs(), DAY_TIER_PERCENT);
            if (ratio.signum() > 0) {
                upTier = tier;
            } else {
                downTier = tier;
            }
        }
        int drawdownTier = valuation.total().compareTo(peak) < 0 ? drawdownTier(peak, valuation.total()) : 0;
        return new AlertState(valuation.at(), peak, peakAt, drawdownTier, null, today, upTier, downTier, null);
    }

    private AlertState dayStep(AlertState state, ValuationRecorded valuation, LocalDate today, List<Alert> alerts) {
        int upTier = state.dayUpTier();
        int downTier = state.dayDownTier();
        if (!today.equals(state.day())) {
            upTier = 0;
            downTier = 0;
        }
        if (valuation.dayChangeRatio().isPresent()) {
            BigDecimal ratio = valuation.dayChangeRatio().get();
            int tier = floorTier(ratio.abs(), DAY_TIER_PERCENT);
            boolean up = ratio.signum() > 0;
            if (tier > (up ? upTier : downTier)) {
                alerts.add(new DayMoveAlert(
                        valuation.at(),
                        valuation.total(),
                        valuation.dayChange(),
                        ratio.setScale(RATIO_SCALE, RoundingMode.HALF_UP),
                        tier * DAY_TIER_PERCENT.intValue()));
                if (up) {
                    upTier = tier;
                } else {
                    downTier = tier;
                }
            }
        }
        return new AlertState(
                valuation.at(),
                state.peak(),
                state.peakAt(),
                state.drawdownTier(),
                state.recordNotifiedOn(),
                today,
                upTier,
                downTier,
                state.lastAdjustedAt());
    }

    private AlertState allTimeHighStep(
            AlertState state, ValuationRecorded valuation, LocalDate today, List<Alert> alerts) {
        if (valuation.total().compareTo(state.peak()) <= 0) {
            return state;
        }
        LocalDate notifiedOn = state.recordNotifiedOn();
        if (!today.equals(notifiedOn)) {
            alerts.add(new AllTimeHighAlert(valuation.at(), valuation.total(), state.peak()));
            notifiedOn = today;
        }
        return new AlertState(
                valuation.at(),
                valuation.total(),
                valuation.at(),
                0,
                notifiedOn,
                state.day(),
                state.dayUpTier(),
                state.dayDownTier(),
                state.lastAdjustedAt());
    }

    private AlertState drawdownStep(AlertState state, ValuationRecorded valuation, List<Alert> alerts) {
        if (state.peak().signum() <= 0 || valuation.total().compareTo(state.peak()) >= 0) {
            return state;
        }
        int tier = drawdownTier(state.peak(), valuation.total());
        if (tier <= state.drawdownTier()) {
            return state;
        }
        BigDecimal ratio =
                state.peak().subtract(valuation.total()).divide(state.peak(), RATIO_SCALE, RoundingMode.HALF_UP);
        alerts.add(new DrawdownAlert(
                valuation.at(),
                valuation.total(),
                state.peak(),
                state.peakAt(),
                ratio,
                tier * DRAWDOWN_TIER_PERCENT.intValue()));
        return new AlertState(
                valuation.at(),
                state.peak(),
                state.peakAt(),
                tier,
                state.recordNotifiedOn(),
                state.day(),
                state.dayUpTier(),
                state.dayDownTier(),
                state.lastAdjustedAt());
    }

    private static int drawdownTier(BigDecimal peak, BigDecimal total) {
        return peak.subtract(total)
                .multiply(HUNDRED)
                .divide(peak.multiply(DRAWDOWN_TIER_PERCENT), 0, RoundingMode.FLOOR)
                .intValueExact();
    }

    private static int floorTier(BigDecimal ratio, BigDecimal tierPercent) {
        return ratio.multiply(HUNDRED)
                .divide(tierPercent, 0, RoundingMode.FLOOR)
                .intValueExact();
    }
}
