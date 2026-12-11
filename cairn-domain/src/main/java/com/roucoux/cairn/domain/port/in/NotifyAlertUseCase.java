package com.roucoux.cairn.domain.port.in;

import com.roucoux.cairn.domain.model.event.Alert;

public interface NotifyAlertUseCase {

    void notify(Alert alert);
}
