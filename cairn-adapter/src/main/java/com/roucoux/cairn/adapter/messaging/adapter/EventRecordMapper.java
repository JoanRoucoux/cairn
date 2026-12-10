package com.roucoux.cairn.adapter.messaging.adapter;

import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.events.AssetClass;
import com.roucoux.cairn.events.EventMetadata;
import com.roucoux.cairn.events.RefreshCompletedEvent;
import com.roucoux.cairn.events.RefreshTrigger;
import java.util.List;

final class EventRecordMapper {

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
}
