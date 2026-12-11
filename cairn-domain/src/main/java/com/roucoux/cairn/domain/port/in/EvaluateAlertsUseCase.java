package com.roucoux.cairn.domain.port.in;

import com.roucoux.cairn.domain.model.event.ValuationRecorded;

public interface EvaluateAlertsUseCase {

    void evaluate(ValuationRecorded valuation);
}
