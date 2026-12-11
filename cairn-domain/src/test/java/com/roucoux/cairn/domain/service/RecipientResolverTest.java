package com.roucoux.cairn.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.roucoux.cairn.domain.model.Language;
import com.roucoux.cairn.domain.model.LinkedChat;
import com.roucoux.cairn.domain.model.Preferences;
import com.roucoux.cairn.domain.model.Recipient;
import com.roucoux.cairn.domain.model.TelegramLink;
import com.roucoux.cairn.domain.model.Theme;
import com.roucoux.cairn.domain.port.out.TelegramLinkPort;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RecipientResolverTest {

    @Test
    void resolvesTheLinkedChatWithTheStoredLanguage() {
        RecipientResolver resolver = new RecipientResolver(
                linkTo(new TelegramLink(new LinkedChat(4242L, "@alex", Instant.parse("2026-09-01T10:00:00Z")), null)),
                () -> new Preferences(Language.EN, Theme.DARK));

        assertThat(resolver.resolve()).contains(new Recipient(4242L, Language.EN));
    }

    @Test
    void resolvesNothingWhenNoChatIsLinked() {
        RecipientResolver resolver =
                new RecipientResolver(linkTo(TelegramLink.NONE), () -> new Preferences(Language.FR, Theme.SYSTEM));

        assertThat(resolver.resolve()).isEmpty();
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
