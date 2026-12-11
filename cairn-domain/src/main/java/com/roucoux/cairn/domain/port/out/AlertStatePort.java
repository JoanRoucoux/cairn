package com.roucoux.cairn.domain.port.out;

import com.roucoux.cairn.domain.model.AlertState;
import java.util.Optional;

public interface AlertStatePort {

    Optional<AlertState> load();

    void save(AlertState state);
}
