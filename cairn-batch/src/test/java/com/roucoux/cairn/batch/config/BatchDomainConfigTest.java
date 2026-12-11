package com.roucoux.cairn.batch.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.event.DomainEvent;
import com.roucoux.cairn.domain.model.event.PortfolioAdjusted;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import com.roucoux.cairn.domain.service.PortfolioAdjustmentService;
import com.roucoux.cairn.domain.service.QuoteSavingService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.aop.scope.ScopedProxyUtils;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.stereotype.Component;

class BatchDomainConfigTest {

    @Component("coinGeckoQuoteAdapter")
    @Scope(value = "request", proxyMode = ScopedProxyMode.TARGET_CLASS)
    static class RequestScopedStandIn {}

    @Test
    void rescopesTheCoinGeckoAdaptersTargetBeanDefinitionFromRequestToStep() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(RequestScopedStandIn.class);
            String targetBeanName = ScopedProxyUtils.getTargetBeanName("coinGeckoQuoteAdapter");
            assertThat(context.getBeanFactory()
                            .getBeanDefinition(targetBeanName)
                            .getScope())
                    .isEqualTo("request");

            BeanFactoryPostProcessor processor = BatchDomainConfig.coinGeckoQuoteAdapterStepScoped();
            processor.postProcessBeanFactory(context.getBeanFactory());

            assertThat(context.getBeanFactory()
                            .getBeanDefinition(targetBeanName)
                            .getScope())
                    .isEqualTo("step");
        }
    }

    @Test
    void doesNothingWhenNoScopedTargetIsRegistered() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.refresh();

            BeanFactoryPostProcessor processor = BatchDomainConfig.coinGeckoQuoteAdapterStepScoped();

            assertThatCode(() -> processor.postProcessBeanFactory(context.getBeanFactory()))
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void theWriterSavesTheChunkThroughTheQuoteSavingServiceSoAFirstQuoteIsAnAdjustment() throws Exception {
        BatchDomainConfig config = new BatchDomainConfig();
        List<Quote> saved = new ArrayList<>();
        List<DomainEvent> published = new ArrayList<>();
        SaveQuotePort saveQuote = new SaveQuotePort() {
            @Override
            public void upsert(Quote quote) {
                saved.add(quote);
            }

            @Override
            public void upsertAll(List<Quote> quotes) {
                saved.addAll(quotes);
            }
        };
        PortfolioAdjustmentService adjustments = config.portfolioAdjustmentService(
                () -> new Portfolio(
                        Money.eur(new BigDecimal(1000 + saved.size() * 100)),
                        Money.zeroEur(),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        List.of(),
                        0,
                        0,
                        0),
                published::add,
                Clock.systemUTC());
        QuoteSavingService quoteSaving =
                config.quoteSavingService(saveQuote, Mockito.mock(LoadQuotesPort.class), adjustments);
        Quote quote = new Quote(
                UUID.randomUUID(), LocalDate.now(), new BigDecimal("50"), "EUR", PriceSource.YAHOO, Instant.now());

        config.quoteWriter(quoteSaving).write(Chunk.of(quote));

        assertThat(saved).containsExactly(quote);
        assertThat(published).singleElement().isInstanceOf(PortfolioAdjusted.class);
    }

    @Test
    void clockIsFixedToTheConfiguredZone() {
        Clock clock = new BatchDomainConfig().clock("Europe/Paris");

        assertThat(clock.getZone()).isEqualTo(ZoneId.of("Europe/Paris"));
        assertThat(LocalDate.now(clock)).isEqualTo(LocalDate.now(ZoneId.of("Europe/Paris")));
    }
}
