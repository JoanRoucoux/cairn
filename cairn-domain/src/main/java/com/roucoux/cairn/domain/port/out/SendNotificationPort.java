package com.roucoux.cairn.domain.port.out;

import com.roucoux.cairn.domain.model.Recipient;
import com.roucoux.cairn.domain.model.Summary;
import com.roucoux.cairn.domain.model.event.Alert;

public interface SendNotificationPort {

    void send(Recipient recipient, Summary summary);

    void send(Recipient recipient, Alert alert);
}
