package com.roucoux.cairn.infrastructure.config;

import com.roucoux.cairn.domain.port.in.SetCashBalanceUseCase;
import com.roucoux.cairn.domain.port.in.ValueHoldingUseCase;
import com.roucoux.cairn.domain.port.out.DeleteHoldingPort;
import com.roucoux.cairn.domain.port.out.DeleteInstrumentPort;
import com.roucoux.cairn.domain.port.out.LoadAccountsPort;
import com.roucoux.cairn.domain.port.out.LoadHoldingsPort;
import com.roucoux.cairn.domain.port.out.LoadInstrumentsPort;
import com.roucoux.cairn.domain.port.out.LoadQuotesPort;
import com.roucoux.cairn.domain.port.out.SaveHoldingPort;
import com.roucoux.cairn.domain.port.out.SaveInstrumentPort;
import com.roucoux.cairn.domain.port.out.SaveQuotePort;
import com.roucoux.cairn.domain.service.CashBalanceService;
import com.roucoux.cairn.domain.service.HoldingService;
import com.roucoux.cairn.domain.service.HoldingValuationService;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class HoldingDomainConfig {

    @Bean
    HoldingService holdingService(
            LoadHoldingsPort loadHoldings,
            SaveHoldingPort saveHolding,
            DeleteHoldingPort deleteHolding,
            LoadAccountsPort loadAccounts,
            LoadInstrumentsPort loadInstruments,
            SaveInstrumentPort saveInstrument,
            SaveQuotePort saveQuote,
            DeleteInstrumentPort deleteInstrument,
            Clock clock) {
        return new HoldingService(
                loadHoldings,
                saveHolding,
                deleteHolding,
                loadAccounts,
                loadInstruments,
                saveInstrument,
                saveQuote,
                deleteInstrument,
                clock);
    }

    @Bean
    SetCashBalanceUseCase setCashBalanceUseCase(
            LoadAccountsPort loadAccounts,
            LoadInstrumentsPort loadInstruments,
            SaveInstrumentPort saveInstrument,
            LoadHoldingsPort loadHoldings,
            SaveHoldingPort saveHolding,
            DeleteHoldingPort deleteHolding,
            Clock clock) {
        return new CashBalanceService(
                loadAccounts, loadInstruments, saveInstrument, loadHoldings, saveHolding, deleteHolding, clock);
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
}
