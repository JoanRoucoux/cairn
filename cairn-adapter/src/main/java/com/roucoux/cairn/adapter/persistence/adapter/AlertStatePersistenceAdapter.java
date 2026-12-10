package com.roucoux.cairn.adapter.persistence.adapter;

import com.roucoux.cairn.adapter.persistence.entity.AlertStateEntity;
import com.roucoux.cairn.adapter.persistence.repository.AlertStateJpaRepository;
import com.roucoux.cairn.domain.model.AlertState;
import com.roucoux.cairn.domain.port.out.AlertStatePort;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class AlertStatePersistenceAdapter implements AlertStatePort {

    private final AlertStateJpaRepository repository;

    public AlertStatePersistenceAdapter(AlertStateJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<AlertState> load() {
        return repository.findById(AlertStateEntity.SINGLE_ROW_ID).map(AlertStateEntity::toDomain);
    }

    @Override
    public void save(AlertState state) {
        repository.save(AlertStateEntity.fromDomain(state));
    }
}
