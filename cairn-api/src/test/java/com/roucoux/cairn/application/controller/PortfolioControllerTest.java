package com.roucoux.cairn.application.controller;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.roucoux.cairn.application.csv.HoldingCsvWriter;
import com.roucoux.cairn.application.csv.PortfolioCsvReader;
import com.roucoux.cairn.application.mapper.AccountRestMapper;
import com.roucoux.cairn.application.mapper.AllocationRestMapper;
import com.roucoux.cairn.application.mapper.HoldingRestMapper;
import com.roucoux.cairn.application.mapper.PortfolioRestMapper;
import com.roucoux.cairn.domain.exception.business.PortfolioImportRejectedException;
import com.roucoux.cairn.domain.model.Account;
import com.roucoux.cairn.domain.model.AccountAllocation;
import com.roucoux.cairn.domain.model.AccountBreakdown;
import com.roucoux.cairn.domain.model.AccountType;
import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.AssetClassAllocation;
import com.roucoux.cairn.domain.model.AssetClassBreakdown;
import com.roucoux.cairn.domain.model.Holding;
import com.roucoux.cairn.domain.model.ImportError;
import com.roucoux.cairn.domain.model.ImportErrorCode;
import com.roucoux.cairn.domain.model.ImportReport;
import com.roucoux.cairn.domain.model.Instrument;
import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.ValuedHolding;
import com.roucoux.cairn.domain.port.in.GetAccountAllocationUseCase;
import com.roucoux.cairn.domain.port.in.GetAssetClassAllocationUseCase;
import com.roucoux.cairn.domain.port.in.GetPortfolioUseCase;
import com.roucoux.cairn.domain.port.in.ValueHoldingUseCase;
import com.roucoux.cairn.domain.port.out.LoadHoldingsPort;
import com.roucoux.cairn.infrastructure.auth.WebAuthnConfig;
import com.roucoux.cairn.infrastructure.transaction.PortfolioImportTransaction;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@TestPropertySource(properties = "app.security.password=test-password")
@WebMvcTest(PortfolioController.class)
@Import({
    WebAuthnConfig.class,
    PortfolioRestMapper.class,
    AllocationRestMapper.class,
    AccountRestMapper.class,
    HoldingRestMapper.class,
    HoldingCsvWriter.class,
    PortfolioCsvReader.class,
    PortfolioControllerTest.ClockConfig.class
})
class PortfolioControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GetPortfolioUseCase getPortfolio;

    @MockitoBean
    private GetAssetClassAllocationUseCase getAssetClassAllocation;

    @MockitoBean
    private GetAccountAllocationUseCase getAccountAllocation;

    @MockitoBean
    private PortfolioImportTransaction importPortfolio;

    @MockitoBean
    private LoadHoldingsPort loadHoldings;

    @MockitoBean
    private ValueHoldingUseCase valueHolding;

    @MockitoBean
    private JdbcOperations jdbcOperations;

    @TestConfiguration
    static class ClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-08-26T20:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Test
    void returnsTheValuedPortfolio() throws Exception {
        when(getPortfolio.get()).thenReturn(aPortfolioOf(new BigDecimal("143729.18")));

        mockMvc.perform(get("/portfolio").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEur").value(143729.18))
                .andExpect(jsonPath("$.holdings").isArray());
    }

    @Test
    void roundsMoneyToTwoDecimalsOnTheWireOnly() throws Exception {
        when(getPortfolio.get()).thenReturn(aPortfolioOf(new BigDecimal("143729.1834567")));

        mockMvc.perform(get("/portfolio").with(user("alex")))
                .andExpect(jsonPath("$.totalEur").value(143729.18));
    }

    @Test
    void reportsAnAbsentUnrealizedGainAsNullNotZero() throws Exception {
        when(getPortfolio.get()).thenReturn(aPortfolioWithoutCostBasis());

        mockMvc.perform(get("/portfolio").with(user("alex")))
                .andExpect(jsonPath("$.unrealizedGainEur").doesNotExist());
    }

    @Test
    void reportsTheLinesQuotedInAnotherCurrencyWithoutRejectingThePortfolio() throws Exception {
        Portfolio portfolio = new Portfolio(
                Money.eur(new BigDecimal("1000")),
                Money.zeroEur(),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(),
                0,
                2,
                1,
                LocalDate.of(2026, 8, 21));
        when(getPortfolio.get()).thenReturn(portfolio);

        mockMvc.perform(get("/portfolio").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEur").value(1000.0))
                .andExpect(jsonPath("$.unvaluedCount").value(2))
                .andExpect(jsonPath("$.nonEurCount").value(1))
                .andExpect(jsonPath("$.sessionDate").value("2026-08-21"));
    }

    @Test
    void refusesAnUnauthenticatedCall() throws Exception {
        mockMvc.perform(get("/portfolio")).andExpect(status().isUnauthorized());
    }

    @Test
    void returnsTheBreakdownByAssetClass() throws Exception {
        when(getAssetClassAllocation.byAssetClass())
                .thenReturn(new AssetClassBreakdown(
                        Money.eur(new BigDecimal("1000")),
                        List.of(new AssetClassAllocation(
                                AssetClass.ETF, Money.eur(new BigDecimal("800.456")), new BigDecimal("0.8"), 3)),
                        0,
                        0));

        mockMvc.perform(get("/portfolio/allocation/classes").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEur").value(1000.0))
                .andExpect(jsonPath("$.items[0].assetClass").value("ETF"))
                .andExpect(jsonPath("$.items[0].valueEur").value(800.46))
                .andExpect(jsonPath("$.items[0].share").value(0.8))
                .andExpect(jsonPath("$.items[0].lineCount").value(3));
    }

    @Test
    void returnsTheBreakdownByAccountWithTheWholeAccount() throws Exception {
        Account account = new Account(UUID.randomUUID(), "Northwind PEA", AccountType.PEA, "Northwind Bank");
        when(getAccountAllocation.byAccount())
                .thenReturn(new AccountBreakdown(
                        Money.eur(new BigDecimal("1000")),
                        List.of(new AccountAllocation(
                                account, Money.eur(new BigDecimal("600")), new BigDecimal("0.6"), 2)),
                        0,
                        0));

        mockMvc.perform(get("/portfolio/allocation/accounts").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].account.id").value(account.id().toString()))
                .andExpect(jsonPath("$.items[0].account.name").value("Northwind PEA"))
                .andExpect(jsonPath("$.items[0].account.type").value("PEA"))
                .andExpect(jsonPath("$.items[0].account.institution").value("Northwind Bank"))
                .andExpect(jsonPath("$.items[0].valueEur").value(600.0))
                .andExpect(jsonPath("$.items[0].lineCount").value(2));
    }

    @Test
    void reportsTheExcludedLineCountsOnBothAllocationEndpoints() throws Exception {
        when(getAssetClassAllocation.byAssetClass())
                .thenReturn(new AssetClassBreakdown(Money.eur(new BigDecimal("1000")), List.of(), 2, 1));
        when(getAccountAllocation.byAccount())
                .thenReturn(new AccountBreakdown(Money.eur(new BigDecimal("1000")), List.of(), 3, 4));

        mockMvc.perform(get("/portfolio/allocation/classes").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unvaluedCount").value(2))
                .andExpect(jsonPath("$.nonEurCount").value(1));
        mockMvc.perform(get("/portfolio/allocation/accounts").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unvaluedCount").value(3))
                .andExpect(jsonPath("$.nonEurCount").value(4));
    }

    @Test
    void refusesAnUnauthenticatedCallOnBothAllocationEndpoints() throws Exception {
        mockMvc.perform(get("/portfolio/allocation/classes")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/portfolio/allocation/accounts")).andExpect(status().isUnauthorized());
    }

    @Test
    void basesTheDayChangeRatioOnTheStartValueOfLinesWithAPreviousQuoteOnly() throws Exception {
        ValuedHolding withPreviousQuote = eurLine(new BigDecimal("10"), new BigDecimal("55.00"), true);
        ValuedHolding withoutPreviousQuote = eurLine(new BigDecimal("5"), new BigDecimal("20.00"), false);
        Portfolio portfolio = new Portfolio(
                Money.eur(new BigDecimal("650")),
                Money.eur(new BigDecimal("50")),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(withPreviousQuote, withoutPreviousQuote),
                0,
                0,
                0,
                LocalDate.of(2026, 8, 26));
        when(getPortfolio.get()).thenReturn(portfolio);

        mockMvc.perform(get("/portfolio").with(user("alex")))
                .andExpect(jsonPath("$.dayChangeRatio").value(0.1));
    }

    @Test
    void servesThePortfolioAsACsvAttachmentDatedToday() throws Exception {
        Holding holding = new Holding(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("10"), null, Instant.EPOCH);
        when(loadHoldings.findAll()).thenReturn(List.of(holding));
        when(valueHolding.valueAll(List.of(holding))).thenReturn(List.of(aValuedHolding(holding)));

        mockMvc.perform(get("/portfolio/export").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                .andExpect(header().string(
                                HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"cairn-2026-08-26.csv\""));
    }

    @Test
    void refusesAnUnauthenticatedExport() throws Exception {
        mockMvc.perform(get("/portfolio/export")).andExpect(status().isUnauthorized());
    }

    @Test
    void importsAPortfolioAndReportsWhatItChanged() throws Exception {
        when(importPortfolio.run(anyList())).thenReturn(new ImportReport(1, 2, 3, 4));

        mockMvc.perform(post("/portfolio/import")
                        .with(user("alex"))
                        .with(csrf())
                        .contentType("text/csv")
                        .content(PortfolioCsvReader.HEADER + "\r\n"
                                + "Sample Broker;PEA;Sample Bank;Tracker;LU0000000001;100;20.00\r\n"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountsCreated").value(1))
                .andExpect(jsonPath("$.instrumentsCreated").value(2))
                .andExpect(jsonPath("$.holdingsCreated").value(3))
                .andExpect(jsonPath("$.holdingsUpdated").value(4));
    }

    @Test
    void listsEveryRefusedRowAsALineNumberedProblemDetail() throws Exception {
        when(importPortfolio.run(anyList()))
                .thenThrow(new PortfolioImportRejectedException(
                        List.of(new ImportError(0, ImportErrorCode.UNRESOLVED_INSTRUMENT, "GGT.PA"))));

        mockMvc.perform(post("/portfolio/import")
                        .with(user("alex"))
                        .with(csrf())
                        .contentType("text/csv")
                        .content(PortfolioCsvReader.HEADER + "\r\n"
                                + "# Sample Broker;PEA;Sample Bank;Tracker;LU0000000001;100;20.00\r\n"
                                + "Sample Broker;PEA;Sample Bank;Tracker;LU0000000001;100;20.00\r\n"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].line").value(3))
                .andExpect(jsonPath("$.errors[0].code").value("UNRESOLVED_INSTRUMENT"))
                .andExpect(jsonPath("$.errors[0].value").value("GGT.PA"));
    }

    @Test
    void listsALineOnASavingsAccountAsARowErrorWithItsCode() throws Exception {
        when(importPortfolio.run(anyList()))
                .thenThrow(new PortfolioImportRejectedException(
                        List.of(new ImportError(0, ImportErrorCode.SAVINGS_ACCOUNT_LINE, "LU0000000001"))));

        mockMvc.perform(post("/portfolio/import")
                        .with(user("alex"))
                        .with(csrf())
                        .contentType("text/csv")
                        .content(PortfolioCsvReader.HEADER + "\r\n"
                                + "Livret A;SAVINGS;Woodgrove Bank;Tracker;LU0000000001;100;20.00\r\n"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].line").value(2))
                .andExpect(jsonPath("$.errors[0].code").value("SAVINGS_ACCOUNT_LINE"))
                .andExpect(jsonPath("$.errors[0].value").value("LU0000000001"));
    }

    @Test
    void servesTheImportTemplateAsItsOwnHeaderRow() throws Exception {
        mockMvc.perform(get("/portfolio/import/template").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(content().string(startsWith("﻿" + PortfolioCsvReader.HEADER)));
    }

    private static ValuedHolding aValuedHolding(Holding holding) {
        Instrument instrument = new Instrument(
                holding.instrumentId(),
                "Apple Inc.",
                "US0378331005",
                "USD",
                AssetClass.EQUITY,
                PriceSource.YAHOO,
                "AAPL",
                null);
        Account account = new Account(holding.accountId(), "Contoso Trading", AccountType.CTO, "Contoso Securities");
        Quote quote = new Quote(
                holding.instrumentId(),
                LocalDate.of(2026, 8, 26),
                new BigDecimal("123.45"),
                "USD",
                PriceSource.YAHOO,
                Instant.parse("2026-08-26T20:00:00Z"));
        return new ValuedHolding(holding, instrument, account, Optional.of(quote), Optional.empty());
    }

    private static Portfolio aPortfolioOf(BigDecimal total) {
        Money totalMoney = Money.eur(total);
        return new Portfolio(
                totalMoney,
                Money.eur(new BigDecimal("100")),
                Optional.of(Money.eur(new BigDecimal("50"))),
                List.of(),
                List.of(),
                List.of(aHolding()),
                0,
                0,
                0,
                LocalDate.of(2026, 8, 26));
    }

    private static Portfolio aPortfolioWithoutCostBasis() {
        return new Portfolio(
                Money.eur(new BigDecimal("1000")),
                Money.eur(new BigDecimal("10")),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(),
                0,
                0,
                0,
                LocalDate.of(2026, 8, 26));
    }

    private static ValuedHolding eurLine(BigDecimal quantity, BigDecimal price, boolean withPreviousQuote) {
        UUID accountId = UUID.randomUUID();
        UUID instrumentId = UUID.randomUUID();
        Holding holding = new Holding(UUID.randomUUID(), accountId, instrumentId, quantity, null, Instant.EPOCH);
        Instrument instrument = new Instrument(
                instrumentId, "Test", null, "EUR", AssetClass.EQUITY, PriceSource.YAHOO, "TEST.PA", null);
        Account account = new Account(accountId, "Contoso Trading", AccountType.CTO, "Contoso Securities");
        Quote quote = new Quote(
                instrumentId,
                LocalDate.of(2026, 8, 26),
                price,
                "EUR",
                PriceSource.YAHOO,
                Instant.parse("2026-08-26T20:00:00Z"));
        Optional<Quote> previousQuote = withPreviousQuote
                ? Optional.of(new Quote(
                        instrumentId,
                        LocalDate.of(2026, 8, 25),
                        new BigDecimal("50.00"),
                        "EUR",
                        PriceSource.YAHOO,
                        Instant.parse("2026-08-25T20:00:00Z")))
                : Optional.empty();
        return new ValuedHolding(holding, instrument, account, Optional.of(quote), previousQuote);
    }

    private static ValuedHolding aHolding() {
        UUID accountId = UUID.randomUUID();
        UUID instrumentId = UUID.randomUUID();
        Holding holding =
                new Holding(UUID.randomUUID(), accountId, instrumentId, new BigDecimal("10"), null, Instant.EPOCH);
        Instrument instrument = new Instrument(
                instrumentId, "Apple Inc.", "US0378331005", "USD", AssetClass.EQUITY, PriceSource.YAHOO, "AAPL", null);
        Account account = new Account(accountId, "Contoso Trading", AccountType.CTO, "Contoso Securities");
        Quote quote = new Quote(
                instrumentId,
                LocalDate.of(2026, 8, 26),
                new BigDecimal("123.45"),
                "USD",
                PriceSource.YAHOO,
                Instant.parse("2026-08-26T20:00:00Z"));
        return new ValuedHolding(holding, instrument, account, Optional.of(quote), Optional.empty());
    }
}
