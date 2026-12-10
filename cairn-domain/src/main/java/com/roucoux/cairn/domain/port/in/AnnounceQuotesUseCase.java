package com.roucoux.cairn.domain.port.in;

import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import java.util.Set;

public interface AnnounceQuotesUseCase {

    void refreshCompleted(Set<AssetClass> assetClasses, int refreshed, int failed, RefreshTrigger trigger);
}
