package com.roucoux.cairn.kafka.consumer;

import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.model.event.DayMoveAlert;
import com.roucoux.cairn.domain.model.event.DrawdownAlert;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.model.event.ValuationRecorded;
import com.roucoux.cairn.events.AllTimeHighAlertEvent;
import com.roucoux.cairn.events.DayMoveAlertEvent;
import com.roucoux.cairn.events.DrawdownAlertEvent;
import com.roucoux.cairn.events.PortfolioAdjustedEvent;
import com.roucoux.cairn.events.ValuationRecordedEvent;
import java.util.Optional;

final class AlertEventMapper {

    private AlertEventMapper() {}

    static ValuationRecorded toDomain(ValuationRecordedEvent event) {
        return new ValuationRecorded(
                event.getAt(), event.getTotal(), event.getDayChange(), Optional.ofNullable(event.getDayChangeRatio()));
    }

    static PortfolioAdjusted toDomain(PortfolioAdjustedEvent event) {
        return new PortfolioAdjusted(event.getAt(), event.getTotalBefore(), event.getDelta());
    }

    static DayMoveAlert toDomain(DayMoveAlertEvent event) {
        return new DayMoveAlert(
                event.getAt(),
                event.getTotal(),
                event.getDayChange(),
                event.getDayChangeRatio(),
                event.getTierPercent());
    }

    static AllTimeHighAlert toDomain(AllTimeHighAlertEvent event) {
        return new AllTimeHighAlert(event.getAt(), event.getTotal(), event.getPreviousPeak());
    }

    static DrawdownAlert toDomain(DrawdownAlertEvent event) {
        return new DrawdownAlert(
                event.getAt(),
                event.getTotal(),
                event.getPeak(),
                event.getPeakAt(),
                event.getDrawdownRatio(),
                event.getTierPercent());
    }
}
