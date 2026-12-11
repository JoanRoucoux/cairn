package com.roucoux.cairn.adapter.messaging.adapter;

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
import java.math.RoundingMode;
import java.util.List;

final class EventRecordMapper {

    private static final int MONEY_SCALE = 4;
    private static final int RATIO_SCALE = 6;

    private EventRecordMapper() {}

    static RefreshCompletedEvent toRecord(RefreshCompleted event, EventMetadata metadata) {
        List<AssetClass> assetClasses = event.assetClasses().stream()
                .map(assetClass -> AssetClass.valueOf(assetClass.name()))
                .sorted()
                .toList();
        return RefreshCompletedEvent.newBuilder()
                .setMetadata(metadata)
                .setAssetClasses(assetClasses)
                .setRefreshed(event.refreshed())
                .setFailed(event.failed())
                .setTrigger(RefreshTrigger.valueOf(event.trigger().name()))
                .build();
    }

    static ValuationRecordedEvent toRecord(ValuationRecorded event, EventMetadata metadata) {
        return ValuationRecordedEvent.newBuilder()
                .setMetadata(metadata)
                .setAt(event.at())
                .setTotal(money(event.total()))
                .setDayChange(money(event.dayChange()))
                .setDayChangeRatio(event.dayChangeRatio()
                        .map(ratio -> ratio.setScale(RATIO_SCALE, RoundingMode.HALF_UP))
                        .orElse(null))
                .build();
    }

    static PortfolioAdjustedEvent toRecord(PortfolioAdjusted event, EventMetadata metadata) {
        return PortfolioAdjustedEvent.newBuilder()
                .setMetadata(metadata)
                .setAt(event.at())
                .setTotalBefore(money(event.totalBefore()))
                .setDelta(money(event.delta()))
                .build();
    }

    static DayMoveAlertEvent toRecord(DayMoveAlert event, EventMetadata metadata) {
        return DayMoveAlertEvent.newBuilder()
                .setMetadata(metadata)
                .setAt(event.at())
                .setTotal(money(event.total()))
                .setDayChange(money(event.dayChange()))
                .setDayChangeRatio(ratio(event.dayChangeRatio()))
                .setTierPercent(event.tierPercent())
                .build();
    }

    static AllTimeHighAlertEvent toRecord(AllTimeHighAlert event, EventMetadata metadata) {
        return AllTimeHighAlertEvent.newBuilder()
                .setMetadata(metadata)
                .setAt(event.at())
                .setTotal(money(event.total()))
                .setPreviousPeak(money(event.previousPeak()))
                .build();
    }

    static DrawdownAlertEvent toRecord(DrawdownAlert event, EventMetadata metadata) {
        return DrawdownAlertEvent.newBuilder()
                .setMetadata(metadata)
                .setAt(event.at())
                .setTotal(money(event.total()))
                .setPeak(money(event.peak()))
                .setPeakAt(event.peakAt())
                .setDrawdownRatio(ratio(event.drawdownRatio()))
                .setTierPercent(event.tierPercent())
                .build();
    }

    private static BigDecimal ratio(BigDecimal value) {
        return value.setScale(RATIO_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }
}
