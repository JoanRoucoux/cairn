package com.roucoux.cairn.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.RefreshCompleted;
import com.roucoux.cairn.domain.model.event.RefreshTrigger;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class QuoteAnnouncementServiceTest {

    @Test
    void announcesTheEndOfARefreshWithItsCounts() {
        List<DomainEvent> published = new ArrayList<>();
        new QuoteAnnouncementService(published::add)
                .refreshCompleted(Set.of(AssetClass.ETF), 7, 1, RefreshTrigger.BATCH);

        assertThat(published)
                .singleElement()
                .isEqualTo(new RefreshCompleted(Set.of(AssetClass.ETF), 7, 1, RefreshTrigger.BATCH));
    }
}
