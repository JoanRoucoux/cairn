package com.roucoux.cairn.infrastructure.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

import com.roucoux.cairn.domain.exception.business.AccountNotEmptyException;
import com.roucoux.cairn.domain.model.Account;
import com.roucoux.cairn.domain.model.AccountType;
import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.Holding;
import com.roucoux.cairn.domain.model.ImportRow;
import com.roucoux.cairn.domain.model.InstrumentCandidate;
import com.roucoux.cairn.domain.model.NewInstrument;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.port.in.ManageAccountUseCase;
import com.roucoux.cairn.domain.port.in.RecordManualQuoteUseCase;
import com.roucoux.cairn.domain.port.in.ResolveInstrumentUseCase;
import com.roucoux.cairn.domain.port.out.SaveHoldingPort;
import com.roucoux.cairn.events.PortfolioAdjustedEvent;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.apache.avro.specific.SpecificRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Import(ManualEditAdjustmentTransactionIT.FailingHoldingSave.class)
@TestPropertySource(
        properties = {
            "spring.liquibase.change-log=classpath:db/changelog/changelog-master.xml",
            "app.security.password=test-password"
        })
@Testcontainers
class ManualEditAdjustmentTransactionIT {

    static volatile boolean failHoldingSave;

    private final List<Boolean> sendsInsideASynchronization = new ArrayList<>();

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @MockitoBean
    private KafkaTemplate<String, SpecificRecord> kafkaTemplate;

    @Autowired
    private ManageAccountUseCase manageAccount;

    @Autowired
    private RecordManualQuoteUseCase recordManualQuote;

    @Autowired
    private CashBalanceTransaction cashBalance;

    @Autowired
    private HoldingTransaction holdingTransaction;

    @Autowired
    private AccountDeletionTransaction accountDeletion;

    @Autowired
    private PortfolioImportTransaction portfolioImport;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void reset() {
        failHoldingSave = false;
        forgetSends();
        doAnswer(invocation -> {
                    sendsInsideASynchronization.add(TransactionSynchronizationManager.isSynchronizationActive());
                    return null;
                })
                .when(kafkaTemplate)
                .send(anyString(), any(), any(SpecificRecord.class));
    }

    @Test
    void settingACashBalanceSendsTheDifferenceAfterCommit() {
        Account account = manageAccount.create("Northwind Livret", AccountType.SAVINGS, "Northwind Bank");
        cashBalance.run(account.id(), new BigDecimal("1000"));
        forgetSends();

        cashBalance.run(account.id(), new BigDecimal("1500"));

        assertThat(sendsInsideASynchronization).containsExactly(true);
        assertThat(adjustments())
                .singleElement()
                .satisfies(event -> assertThat(event.getDelta()).isEqualByComparingTo("500"));
    }

    @Test
    void buyingSendsTheQuantityTimesTheCurrentQuote() {
        Account account = manageAccount.create("Contoso Broker", AccountType.CTO, "Contoso Bank");
        Holding holding = holdingTransaction.createWithNewInstrument(
                account.id(),
                new NewInstrument(
                        "Woodgrove Notes", AssetClass.BOND, PriceSource.MANUAL, null, null, null, new BigDecimal("20")),
                new BigDecimal("10"),
                new BigDecimal("18"));
        forgetSends();

        holdingTransaction.buy(holding.id(), new BigDecimal("5"), new BigDecimal("18"));

        assertThat(sendsInsideASynchronization).containsExactly(true);
        assertThat(adjustments())
                .singleElement()
                .satisfies(event -> assertThat(event.getDelta()).isEqualByComparingTo("100"));
    }

    @Test
    void deletingANonEmptyAccountSendsNothing() {
        Account account = manageAccount.create("Woodgrove Compte", AccountType.CTO, "Woodgrove Bank");
        holdingTransaction.createWithNewInstrument(
                account.id(),
                new NewInstrument(
                        "Woodgrove Bonds", AssetClass.BOND, PriceSource.MANUAL, null, null, null, new BigDecimal("20")),
                new BigDecimal("10"),
                new BigDecimal("18"));
        forgetSends();

        assertThatThrownBy(() -> accountDeletion.run(account.id())).isInstanceOf(AccountNotEmptyException.class);

        assertThat(adjustments()).isEmpty();
    }

    @Test
    void anImportFailingInsideApplySendsNothing() {
        failHoldingSave = true;

        assertThatThrownBy(() -> portfolioImport.run(List.of(new ImportRow(
                        "Northwind Import",
                        AccountType.PEA,
                        "Northwind Bank",
                        "Contoso Tracker",
                        "CTT.PA",
                        new BigDecimal("10"),
                        new BigDecimal("5")))))
                .isInstanceOf(IllegalStateException.class);

        assertThat(adjustments()).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from accounts where name = 'Northwind Import'", Integer.class))
                .isZero();
    }

    @Test
    void aManualQuoteAndAnAccountCreationSendNoAdjustment() {
        Account account = manageAccount.create("Contoso Quotes", AccountType.CTO, "Contoso Bank");
        Holding holding = holdingTransaction.createWithNewInstrument(
                account.id(),
                new NewInstrument(
                        "Woodgrove Fund", AssetClass.FUND, PriceSource.MANUAL, null, null, null, new BigDecimal("10")),
                new BigDecimal("10"),
                new BigDecimal("10"));
        forgetSends();

        manageAccount.create("Northwind Empty", AccountType.SAVINGS, "Northwind Bank");
        recordManualQuote.record(holding.instrumentId(), LocalDate.now(), new BigDecimal("12"));

        assertThat(adjustments()).isEmpty();
    }

    @Test
    void creatingALineOnAnExistingTitleSendsQuantityTimesQuote() {
        Account first = manageAccount.create("Northwind Titres", AccountType.CTO, "Northwind Bank");
        Holding existing = holdingTransaction.createWithNewInstrument(
                first.id(), manualNotes("Woodgrove Create"), new BigDecimal("10"), new BigDecimal("18"));
        Account second = manageAccount.create("Contoso Titres", AccountType.CTO, "Contoso Bank");
        forgetSends();

        holdingTransaction.create(second.id(), existing.instrumentId(), new BigDecimal("4"), new BigDecimal("18"));

        assertThat(sendsInsideASynchronization).containsExactly(true);
        assertThat(adjustments())
                .singleElement()
                .satisfies(event -> assertThat(event.getDelta()).isEqualByComparingTo("80"));
    }

    @Test
    void sellingSendsTheNegativeQuantityTimesQuote() {
        Account account = manageAccount.create("Woodgrove Vente", AccountType.CTO, "Woodgrove Bank");
        Holding holding = holdingTransaction.createWithNewInstrument(
                account.id(), manualNotes("Woodgrove Sell"), new BigDecimal("10"), new BigDecimal("18"));
        forgetSends();

        holdingTransaction.sell(holding.id(), new BigDecimal("3"));

        assertThat(sendsInsideASynchronization).containsExactly(true);
        assertThat(adjustments())
                .singleElement()
                .satisfies(event -> assertThat(event.getDelta()).isEqualByComparingTo("-60"));
    }

    @Test
    void deletingALineSendsItsWholeValueNegated() {
        Account account = manageAccount.create("Contoso Suppression", AccountType.CTO, "Contoso Bank");
        Holding holding = holdingTransaction.createWithNewInstrument(
                account.id(), manualNotes("Woodgrove Delete"), new BigDecimal("10"), new BigDecimal("18"));
        forgetSends();

        holdingTransaction.delete(holding.id());

        assertThat(sendsInsideASynchronization).containsExactly(true);
        assertThat(adjustments())
                .singleElement()
                .satisfies(event -> assertThat(event.getDelta()).isEqualByComparingTo("-200"));
    }

    @Test
    void deletingACashOnlyAccountSendsItsBalanceNegated() {
        Account account = manageAccount.create("Northwind Cash", AccountType.SAVINGS, "Northwind Bank");
        cashBalance.run(account.id(), new BigDecimal("700"));
        forgetSends();

        accountDeletion.run(account.id());

        assertThat(sendsInsideASynchronization).containsExactly(true);
        assertThat(adjustments())
                .singleElement()
                .satisfies(event -> assertThat(event.getDelta()).isEqualByComparingTo("-700"));
    }

    @Test
    void aSuccessfulImportSendsTheValueOfTheImportedLines() {
        Account first = manageAccount.create("Woodgrove Source", AccountType.CTO, "Woodgrove Bank");
        holdingTransaction.createWithNewInstrument(
                first.id(),
                new NewInstrument(
                        "Woodgrove Tracker",
                        AssetClass.ETF,
                        PriceSource.MANUAL,
                        null,
                        "XS0000000009",
                        null,
                        new BigDecimal("20")),
                new BigDecimal("1"),
                new BigDecimal("18"));
        forgetSends();

        portfolioImport.run(List.of(new ImportRow(
                "Northwind Imported",
                AccountType.PEA,
                "Northwind Bank",
                "Woodgrove Tracker",
                "XS0000000009",
                new BigDecimal("10"),
                new BigDecimal("5"))));

        assertThat(sendsInsideASynchronization).containsExactly(true);
        assertThat(adjustments())
                .singleElement()
                .satisfies(event -> assertThat(event.getDelta()).isEqualByComparingTo("200"));
    }

    private static NewInstrument manualNotes(String name) {
        return new NewInstrument(name, AssetClass.BOND, PriceSource.MANUAL, null, null, null, new BigDecimal("20"));
    }

    private void forgetSends() {
        clearInvocations(kafkaTemplate);
        sendsInsideASynchronization.clear();
    }

    @Test
    void aRollbackAfterAMeasuredEditSendsNothing() {
        Account account = manageAccount.create("Northwind Rollback", AccountType.SAVINGS, "Northwind Bank");
        cashBalance.run(account.id(), new BigDecimal("1000"));
        forgetSends();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            cashBalance.run(account.id(), new BigDecimal("1500"));
            status.setRollbackOnly();
        });

        assertThat(adjustments()).isEmpty();
        assertThat(sendsInsideASynchronization).isEmpty();
    }

    private List<PortfolioAdjustedEvent> adjustments() {
        ArgumentCaptor<SpecificRecord> records = ArgumentCaptor.forClass(SpecificRecord.class);
        verify(kafkaTemplate, atLeast(0)).send(anyString(), any(), records.capture());
        return records.getAllValues().stream()
                .filter(PortfolioAdjustedEvent.class::isInstance)
                .map(PortfolioAdjustedEvent.class::cast)
                .toList();
    }

    @TestConfiguration
    static class FailingHoldingSave {

        @Bean
        static BeanPostProcessor failingSaveHolding() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (!(bean instanceof SaveHoldingPort)) {
                        return bean;
                    }
                    return Proxy.newProxyInstance(
                            bean.getClass().getClassLoader(),
                            ClassUtils.getAllInterfaces(bean),
                            (proxy, method, args) -> {
                                try {
                                    Object result = method.invoke(bean, args);
                                    if (failHoldingSave
                                            && method.getName().equals("save")
                                            && args[0] instanceof Holding) {
                                        throw new IllegalStateException("write failed");
                                    }
                                    return result;
                                } catch (InvocationTargetException failure) {
                                    throw failure.getCause();
                                }
                            });
                }
            };
        }

        @Bean
        @Primary
        ResolveInstrumentUseCase contosoResolver() {
            return query -> List.of(new InstrumentCandidate(
                    "Contoso Tracker",
                    PriceSource.YAHOO,
                    "CTT.PA",
                    AssetClass.ETF,
                    "Paris",
                    null,
                    "CTT",
                    new BigDecimal("12"),
                    "EUR"));
        }
    }
}
