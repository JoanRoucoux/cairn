package com.roucoux.cairn.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.roucoux.cairn.domain.exception.technical.NotificationDeliveryException;
import com.roucoux.cairn.domain.model.Language;
import com.roucoux.cairn.domain.model.LinkedChat;
import com.roucoux.cairn.domain.model.Preferences;
import com.roucoux.cairn.domain.model.Recipient;
import com.roucoux.cairn.domain.model.Summary;
import com.roucoux.cairn.domain.model.TelegramLink;
import com.roucoux.cairn.domain.model.Theme;
import com.roucoux.cairn.domain.model.event.Alert;
import com.roucoux.cairn.domain.model.event.AllTimeHighAlert;
import com.roucoux.cairn.domain.port.out.SendNotificationPort;
import com.roucoux.cairn.domain.port.out.TelegramLinkPort;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import org.junit.jupiter.api.Test;

class AlertNotificationServiceTest {

    private static final Alert ALERT = new AllTimeHighAlert(
            Instant.parse("2026-12-10T10:00:00Z"), new BigDecimal("100000"), new BigDecimal("95000"));

    @Test
    void notifySendsToTheLinkedChatInItsLanguage() {
        List<Recipient> recipients = new ArrayList<>();
        List<Alert> alerts = new ArrayList<>();

        service(linked(), new SendNotificationPort() {
                    @Override
                    public void send(Recipient recipient, Summary summary) {
                        throw new AssertionError("not expected");
                    }

                    @Override
                    public void send(Recipient recipient, Alert alert) {
                        recipients.add(recipient);
                        alerts.add(alert);
                    }
                })
                .notify(ALERT);

        assertThat(recipients).containsExactly(new Recipient(4242L, Language.EN));
        assertThat(alerts).containsExactly(ALERT);
    }

    @Test
    void notifyWithoutALinkedChatSendsNothingAndLogsAtInfo() {
        try (CapturedLog log = CapturedLog.of(AlertNotificationService.class)) {
            service(unlinked(), failing()).notify(ALERT);

            assertThat(log.records()).hasSize(1);
            assertThat(log.records().get(0).getLevel()).isEqualTo(Level.INFO);
            assertThat(log.records().get(0).getMessage()).doesNotContain("100000");
        }
    }

    @Test
    void aDeliveryFailurePropagates() {
        SendNotificationPort failing = new SendNotificationPort() {
            @Override
            public void send(Recipient recipient, Summary summary) {
                throw new AssertionError("not expected");
            }

            @Override
            public void send(Recipient recipient, Alert alert) {
                throw new NotificationDeliveryException("telegram down");
            }
        };

        assertThatThrownBy(() -> service(linked(), failing).notify(ALERT))
                .isInstanceOf(NotificationDeliveryException.class);
    }

    private static SendNotificationPort failing() {
        return new SendNotificationPort() {
            @Override
            public void send(Recipient recipient, Summary summary) {
                throw new AssertionError("not expected");
            }

            @Override
            public void send(Recipient recipient, Alert alert) {
                throw new AssertionError("not expected");
            }
        };
    }

    private static AlertNotificationService service(TelegramLinkPort link, SendNotificationPort send) {
        return new AlertNotificationService(
                new RecipientResolver(link, () -> new Preferences(Language.EN, Theme.DARK)), send);
    }

    private static TelegramLinkPort linked() {
        return linkTo(new TelegramLink(new LinkedChat(4242L, "@alex", Instant.parse("2026-09-01T10:00:00Z")), null));
    }

    private static TelegramLinkPort unlinked() {
        return linkTo(TelegramLink.NONE);
    }

    private static TelegramLinkPort linkTo(TelegramLink link) {
        return new TelegramLinkPort() {
            @Override
            public TelegramLink load() {
                return link;
            }

            @Override
            public TelegramLink save(TelegramLink saved) {
                throw new AssertionError("not expected");
            }
        };
    }
}
