package com.roucoux.cairn.domain.port.in;

import com.roucoux.cairn.domain.model.IntradayDay;
import java.time.LocalDate;
import java.time.ZoneId;

public interface GetIntradayHistoryUseCase {

    IntradayDay intraday(LocalDate date, ZoneId zone);

    IntradayDay currentSession(ZoneId zone);
}
