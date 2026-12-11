package com.roucoux.cairn.domain.model.event;

public sealed interface DomainEvent permits RefreshCompleted, ValuationRecorded, PortfolioAdjusted, Alert {}
