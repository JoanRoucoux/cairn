package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.LinkedChat;
import com.roucoux.cairn.domain.model.Recipient;
import com.roucoux.cairn.domain.port.out.LoadPreferencesPort;
import com.roucoux.cairn.domain.port.out.TelegramLinkPort;
import java.util.Optional;

public class RecipientResolver {

    private final TelegramLinkPort telegramLink;
    private final LoadPreferencesPort loadPreferences;

    public RecipientResolver(TelegramLinkPort telegramLink, LoadPreferencesPort loadPreferences) {
        this.telegramLink = telegramLink;
        this.loadPreferences = loadPreferences;
    }

    public Optional<Recipient> resolve() {
        LinkedChat chat = telegramLink.load().chat();
        if (chat == null) {
            return Optional.empty();
        }
        return Optional.of(new Recipient(chat.chatId(), loadPreferences.load().language()));
    }
}
