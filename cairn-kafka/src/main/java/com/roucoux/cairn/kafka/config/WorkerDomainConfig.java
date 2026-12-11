package com.roucoux.cairn.kafka.config;

import com.roucoux.cairn.domain.port.in.AnnounceQuotesUseCase;
import com.roucoux.cairn.domain.port.in.GetPerformanceUseCase;
import com.roucoux.cairn.domain.port.in.GetPortfolioUseCase;
import com.roucoux.cairn.domain.port.in.NotifyAlertUseCase;
import com.roucoux.cairn.domain.port.in.RecordQuoteFailureUseCase;
import com.roucoux.cairn.domain.port.in.RecordValuationUseCase;
import com.roucoux.cairn.domain.port.in.RefreshQuotesUseCase;
import com.roucoux.cairn.domain.port.in.ValueHoldingUseCase;
import com.roucoux.cairn.domain.port.out.AlertStatePort;
import com.roucoux.cairn.domain.port.out.FetchQuotePort;
import com.roucoux.cairn.domain.port.out.LoadAccountsPort;
import com.roucoux.cairn.domain.port.out.LoadHoldingsPort;
import com.roucoux.cairn.domain.port.out.LoadInstrumentsPort;
import com.roucoux.cairn.domain.port.out.LoadPreferencesPort;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.LoadSnapshotsPort;
import com.roucoux.cairn.domain.port.out.LoadValuationsPort;
import com.roucoux.cairn.domain.port.out.PublishEventPort;
import com.roucoux.cairn.domain.port.out.RecordQuoteFailurePort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import com.roucoux.cairn.domain.port.out.SaveValuationPort;
import com.roucoux.cairn.domain.port.out.SendNotificationPort;
import com.roucoux.cairn.domain.port.out.TelegramLinkPort;
import com.roucoux.cairn.domain.service.AlertNotificationService;
import com.roucoux.cairn.domain.service.AlertService;
import com.roucoux.cairn.domain.service.HoldingValuationService;
import com.roucoux.cairn.domain.service.PerformanceService;
import com.roucoux.cairn.domain.service.PortfolioAdjustmentService;
import com.roucoux.cairn.domain.service.PortfolioService;
import com.roucoux.cairn.domain.service.QuoteAnnouncementService;
import com.roucoux.cairn.domain.service.QuoteFailureService;
import com.roucoux.cairn.domain.service.QuoteRefreshService;
import com.roucoux.cairn.domain.service.QuoteSavingService;
import com.roucoux.cairn.domain.service.RecipientResolver;
import com.roucoux.cairn.domain.service.SummaryService;
import com.roucoux.cairn.domain.service.ValuationService;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import org.springframework.aop.scope.ScopedProxyUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.GenericBeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

@Configuration(proxyBeanMethods = false)
class WorkerDomainConfig {

    private static final String COIN_GECKO_BEAN_NAME = "coinGeckoQuoteAdapter";

    @Bean
    static BeanFactoryPostProcessor coinGeckoQuoteAdapterPrototypeScoped() {
        return WorkerDomainConfig::rescopeCoinGeckoQuoteAdapterToPrototype;
    }

    private static void rescopeCoinGeckoQuoteAdapterToPrototype(ConfigurableListableBeanFactory beanFactory) {
        String targetBeanName = ScopedProxyUtils.getTargetBeanName(COIN_GECKO_BEAN_NAME);
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)
                || !registry.containsBeanDefinition(targetBeanName)) {
            return;
        }
        String targetClassName = registry.getBeanDefinition(targetBeanName).getBeanClassName();
        GenericBeanDefinition prototypeDefinition = new GenericBeanDefinition();
        prototypeDefinition.setBeanClassName(targetClassName);
        prototypeDefinition.setScope(BeanDefinition.SCOPE_PROTOTYPE);
        registry.removeBeanDefinition(COIN_GECKO_BEAN_NAME);
        registry.removeBeanDefinition(targetBeanName);
        registry.registerBeanDefinition(COIN_GECKO_BEAN_NAME, prototypeDefinition);
    }

    @Bean
    AnnounceQuotesUseCase announceQuotes(PublishEventPort publishEvent) {
        return new QuoteAnnouncementService(publishEvent);
    }

    @Bean
    RecordQuoteFailureUseCase recordQuoteFailureUseCase(RecordQuoteFailurePort recordFailure) {
        return new QuoteFailureService(recordFailure);
    }

    @Bean
    PortfolioAdjustmentService portfolioAdjustmentService(
            GetPortfolioUseCase getPortfolio, PublishEventPort publishEvent, Clock clock) {
        return new PortfolioAdjustmentService(getPortfolio, publishEvent, clock);
    }

    @Bean
    QuoteSavingService quoteSavingService(
            SaveQuotePort saveQuote, LoadQuotesPort loadQuotes, PortfolioAdjustmentService adjustments) {
        return new QuoteSavingService(saveQuote, loadQuotes, adjustments);
    }

    @Bean
    @Scope("prototype")
    RefreshQuotesUseCase refreshQuotes(
            List<FetchQuotePort> fetchers,
            LoadInstrumentsPort loadInstruments,
            QuoteSavingService saveQuote,
            RecordQuoteFailureUseCase recordFailure,
            AnnounceQuotesUseCase announceQuotes) {
        return new QuoteRefreshService(fetchers, loadInstruments, saveQuote, recordFailure, announceQuotes);
    }

    @Bean
    ValueHoldingUseCase valueHoldingUseCase(
            LoadInstrumentsPort loadInstruments,
            LoadAccountsPort loadAccounts,
            LoadQuotesPort loadQuotes,
            Clock clock,
            ZoneId zone) {
        return new HoldingValuationService(loadInstruments, loadAccounts, loadQuotes, clock, zone);
    }

    @Bean
    GetPortfolioUseCase getPortfolioUseCase(
            LoadHoldingsPort loadHoldings, ValueHoldingUseCase valueHolding, Clock clock) {
        return new PortfolioService(loadHoldings, valueHolding, clock);
    }

    @Bean
    RecordValuationUseCase recordValuationUseCase(
            GetPerformanceUseCase getPerformance, SaveValuationPort saveValuation, PublishEventPort publishEvent) {
        return new ValuationService(getPerformance, saveValuation, publishEvent);
    }

    @Bean
    GetPerformanceUseCase getPerformanceUseCase(
            GetPortfolioUseCase getPortfolio, LoadQuotesPort loadQuotes, Clock clock, ZoneId zone) {
        return new PerformanceService(getPortfolio, loadQuotes, clock, zone);
    }

    @Bean
    RecipientResolver recipientResolver(TelegramLinkPort telegramLink, LoadPreferencesPort loadPreferences) {
        return new RecipientResolver(telegramLink, loadPreferences);
    }

    @Bean
    SummaryService summaryService(
            GetPerformanceUseCase getPerformance,
            GetPortfolioUseCase getPortfolio,
            RecipientResolver recipients,
            SendNotificationPort sendNotification,
            Clock clock,
            ZoneId zone) {
        return new SummaryService(getPerformance, getPortfolio, recipients, sendNotification, clock, zone);
    }

    @Bean
    NotifyAlertUseCase notifyAlertUseCase(RecipientResolver recipients, SendNotificationPort sendNotification) {
        return new AlertNotificationService(recipients, sendNotification);
    }

    @Bean
    AlertService alertService(
            AlertStatePort alertState,
            LoadSnapshotsPort loadSnapshots,
            LoadValuationsPort loadValuations,
            PublishEventPort publishEvent,
            ZoneId zone) {
        return new AlertService(alertState, loadSnapshots, loadValuations, publishEvent, zone);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ZoneId zone(@Value("${app.zone}") String zone) {
        return ZoneId.of(zone);
    }
}
