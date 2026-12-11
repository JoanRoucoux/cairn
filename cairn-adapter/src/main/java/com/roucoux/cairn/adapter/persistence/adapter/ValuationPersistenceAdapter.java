package com.roucoux.cairn.adapter.persistence.adapter;

import com.roucoux.cairn.adapter.persistence.entity.IntradayValuationEntity;
import com.roucoux.cairn.adapter.persistence.repository.IntradayValuationJpaRepository;
import com.roucoux.cairn.domain.model.IntradayValuation;
import com.roucoux.cairn.domain.port.out.LoadValuationsPort;
import com.roucoux.cairn.domain.port.out.SaveValuationPort;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class ValuationPersistenceAdapter implements LoadValuationsPort, SaveValuationPort {

    private final IntradayValuationJpaRepository repository;

    public ValuationPersistenceAdapter(IntradayValuationJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<IntradayValuation> findBetween(Instant from, Instant to) {
        return repository.findByAtGreaterThanEqualAndAtLessThanOrderByAtAsc(from, to).stream()
                .map(IntradayValuationEntity::toDomain)
                .toList();
    }

    @Override
    public Optional<IntradayValuation> findHighestBefore(Instant before) {
        return repository.findFirstByAtLessThanOrderByTotalEurDescAtAsc(before).map(IntradayValuationEntity::toDomain);
    }

    @Override
    public void upsert(IntradayValuation valuation) {
        repository.upsert(valuation.at(), valuation.totalEur());
    }

    @Override
    public void deleteBefore(Instant cutoff) {
        repository.deleteByAtBefore(cutoff);
    }
}
