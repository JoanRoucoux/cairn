package com.roucoux.cairn.domain.model.event;

public sealed interface Alert extends DomainEvent permits DayMoveAlert, AllTimeHighAlert, DrawdownAlert {}
