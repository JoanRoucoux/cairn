package com.roucoux.cairn.domain.port.out;

import com.roucoux.cairn.domain.model.IntradayValuation;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LoadValuationsPort {

    List<IntradayValuation> findBetween(Instant from, Instant to);

    Optional<IntradayValuation> findHighestBefore(Instant before);
}
