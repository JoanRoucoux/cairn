package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.event.Alert;
import com.roucoux.cairn.domain.port.in.NotifyAlertUseCase;
import com.roucoux.cairn.domain.port.out.SendNotificationPort;
import java.lang.System.Logger.Level;

public class AlertNotificationService implements NotifyAlertUseCase {

    private static final System.Logger LOG = System.getLogger(AlertNotificationService.class.getName());

    private final RecipientResolver recipients;
    private final SendNotificationPort sendNotification;

    public AlertNotificationService(RecipientResolver recipients, SendNotificationPort sendNotification) {
        this.recipients = recipients;
        this.sendNotification = sendNotification;
    }

    @Override
    public void notify(Alert alert) {
        recipients
                .resolve()
                .ifPresentOrElse(
                        recipient -> sendNotification.send(recipient, alert),
                        () -> LOG.log(Level.INFO, "alert not sent: no Telegram chat linked"));
    }
}
