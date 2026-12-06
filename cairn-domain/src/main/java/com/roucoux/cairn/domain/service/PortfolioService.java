package com.roucoux.cairn.domain.service;

import com.roucoux.cairn.domain.model.Allocation;
import com.roucoux.cairn.domain.model.AssetClass;
import com.roucoux.cairn.domain.model.Money;
import com.roucoux.cairn.domain.model.Portfolio;
import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import com.roucoux.cairn.domain.model.ValuedHolding;
import com.roucoux.cairn.domain.port.in.GetPortfolioUseCase;
import com.roucoux.cairn.domain.port.in.ValueHoldingUseCase;
import com.roucoux.cairn.domain.port.out.LoadHoldingsPort;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

public class PortfolioService implements GetPortfolioUseCase {

    private final LoadHoldingsPort loadHoldings;
    private final ValueHoldingUseCase valueHolding;
    private final Clock clock;
    private final ZoneId zone;

    public PortfolioService(LoadHoldingsPort loadHoldings, ValueHoldingUseCase valueHolding, Clock clock, ZoneId zone) {
        this.loadHoldings = loadHoldings;
        this.valueHolding = valueHolding;
        this.clock = clock;
        this.zone = zone;
    }

    @Override
    public Portfolio get() {
        List<ValuedHolding> lines = valueHolding.valueAll(loadHoldings.findAll());
        List<ValuedHolding> valuedLines =
                lines.stream().filter(line -> line.marketValue().isPresent()).toList();

        Money total = valuedLines.stream()
                .map(line -> line.marketValue().orElseThrow())
                .reduce(Money.zeroEur(), Money::plus);

        return new Portfolio(
                total,
                valuedLines.stream().flatMap(line -> line.dayChange().stream()).reduce(Money.zeroEur(), Money::plus),
                unrealizedGain(valuedLines),
                allocate(
                        valuedLines,
                        total,
                        line -> line.instrument().assetClass().name()),
                allocate(valuedLines, total, line -> line.account().name()),
                lines,
                (int) lines.stream().filter(line -> line.isStale(clock)).count(),
                (int) lines.stream().filter(ValuedHolding::isUnpriced).count(),
                (int) lines.stream().filter(ValuedHolding::isNonEur).count(),
                sessionDate(valuedLines));
    }

    private LocalDate sessionDate(List<ValuedHolding> valuedLines) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        return valuedLines.stream()
                .filter(PortfolioService::isEquitySession)
                .flatMap(line -> line.quote().stream())
                .map(Quote::asOf)
                .max(Comparator.naturalOrder())
                .filter(day -> day.isBefore(today))
                .orElse(today);
    }

    private static boolean isEquitySession(ValuedHolding line) {
        AssetClass assetClass = line.instrument().assetClass();
        return (assetClass == AssetClass.EQUITY || assetClass == AssetClass.ETF)
                && line.instrument().priceSource() != PriceSource.MANUAL;
    }

    private static Optional<Money> unrealizedGain(List<ValuedHolding> lines) {
        if (lines.stream().anyMatch(line -> line.unrealizedGain().isEmpty())) {
            return Optional.empty();
        }
        return Optional.of(
                lines.stream().map(line -> line.unrealizedGain().orElseThrow()).reduce(Money.zeroEur(), Money::plus));
    }

    private static List<Allocation> allocate(
            List<ValuedHolding> lines, Money total, Function<ValuedHolding, String> by) {
        Map<String, Money> grouped = new LinkedHashMap<>();
        for (ValuedHolding line : lines) {
            grouped.merge(by.apply(line), line.marketValue().orElseThrow(), Money::plus);
        }
        return grouped.entrySet().stream()
                .map(entry -> new Allocation(entry.getKey(), entry.getValue(), Shares.share(entry.getValue(), total)))
                .sorted(Comparator.comparing(
                                (Allocation allocation) -> allocation.value().amount())
                        .reversed())
                .toList();
    }
}
