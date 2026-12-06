package com.roucoux.cairn.application.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.roucoux.cairn.application.mapper.HistoryRestMapper;
import com.roucoux.cairn.domain.model.HistoryMode;
import com.roucoux.cairn.domain.model.HistoryPoint;
import com.roucoux.cairn.domain.model.IntradayDay;
import com.roucoux.cairn.domain.model.IntradayPoint;
import com.roucoux.cairn.domain.port.in.GetHistoryUseCase;
import com.roucoux.cairn.domain.port.in.GetIntradayHistoryUseCase;
import com.roucoux.cairn.infrastructure.auth.WebAuthnConfig;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@TestPropertySource(properties = "app.security.password=test-password")
@WebMvcTest(HistoryController.class)
@Import({WebAuthnConfig.class, HistoryRestMapper.class, HistoryControllerTest.ZoneConfig.class})
class HistoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GetHistoryUseCase getHistory;

    @MockitoBean
    private GetIntradayHistoryUseCase getIntradayHistory;

    @MockitoBean
    private JdbcOperations jdbcOperations;

    @TestConfiguration
    static class ZoneConfig {
        @Bean
        ZoneId zone() {
            return ZoneId.of("Europe/Paris");
        }

        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-10-18T10:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Test
    void returnsTheSeriesForTheRequestedRange() throws Exception {
        when(getHistory.history(eq(HistoryMode.CONSTANT_MIX), any(), any()))
                .thenReturn(List.of(new HistoryPoint(LocalDate.of(2026, 8, 21), new BigDecimal("143729.18"))));

        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "constant-mix")
                        .param("from", "2026-08-01")
                        .param("to", "2026-08-21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points[0].totalEur").value(143729.18))
                .andExpect(jsonPath("$.reconstructed").value(true));
    }

    @Test
    void marksASnapshotSeriesAsMeasuredNotReconstructed() throws Exception {
        when(getHistory.history(eq(HistoryMode.SNAPSHOT), any(), any())).thenReturn(List.of());

        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "snapshot")
                        .param("from", "2026-08-01")
                        .param("to", "2026-08-21"))
                .andExpect(jsonPath("$.reconstructed").value(false));
    }

    @Test
    void rejectsARangeWhoseEndPrecedesItsStart() throws Exception {
        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "constant-mix")
                        .param("from", "2026-08-21")
                        .param("to", "2026-08-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void readsADateAfterTodayAsToday() throws Exception {
        when(getHistory.history(eq(HistoryMode.SNAPSHOT), any(), any())).thenReturn(List.of());
        LocalDate today = LocalDate.of(2026, 10, 18);

        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "snapshot")
                        .param("from", "2026-08-01")
                        .param("to", "2999-01-01"))
                .andExpect(status().isOk());

        verify(getHistory).history(HistoryMode.SNAPSHOT, LocalDate.of(2026, 8, 1), today);
    }

    @Test
    void answersAnEmptySeriesWithoutCallingTheServiceWhenTheRangeIsEntirelyInTheFuture() throws Exception {
        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "constant-mix")
                        .param("from", "2026-10-19")
                        .param("to", "2999-01-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points").isEmpty());

        verifyNoInteractions(getHistory);
    }

    @Test
    void acceptsTheEarliestStartTheWebAppSendsForItsLongestRange() throws Exception {
        when(getHistory.history(eq(HistoryMode.CONSTANT_MIX), any(), any())).thenReturn(List.of());

        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "constant-mix")
                        .param("from", "1900-01-01")
                        .param("to", "2026-08-21"))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsAStartBeforeTheEarliestSupportedDate() throws Exception {
        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "constant-mix")
                        .param("from", "1899-12-31")
                        .param("to", "2026-08-21"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAnUnknownMode() throws Exception {
        mockMvc.perform(get("/history")
                        .with(user("alex"))
                        .param("mode", "bogus")
                        .param("from", "2026-08-01")
                        .param("to", "2026-08-21"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void refusesAnUnauthenticatedCall() throws Exception {
        mockMvc.perform(get("/history")
                        .param("mode", "constant-mix")
                        .param("from", "2026-08-01")
                        .param("to", "2026-08-21"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsTheDaysIntradayPoints() throws Exception {
        when(getIntradayHistory.intraday(eq(LocalDate.of(2026, 9, 24)), any()))
                .thenReturn(new IntradayDay(
                        LocalDate.of(2026, 9, 24),
                        List.of(new IntradayPoint(
                                Instant.parse("2026-09-24T07:00:00Z"), new BigDecimal("108000.00")))));

        mockMvc.perform(get("/history/intraday").with(user("alex")).param("date", "2026-09-24"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2026-09-24"))
                .andExpect(jsonPath("$.points[0].totalEur").value(108000.00))
                .andExpect(jsonPath("$.points[0].at").value("2026-09-24T07:00:00Z"));
        verify(getIntradayHistory, never()).currentSession(any());
    }

    @Test
    void returnsTheCurrentSessionWhenNoDateIsGiven() throws Exception {
        when(getIntradayHistory.currentSession(any()))
                .thenReturn(new IntradayDay(
                        LocalDate.of(2026, 10, 16),
                        List.of(new IntradayPoint(
                                Instant.parse("2026-10-16T07:00:00Z"), new BigDecimal("109000.00")))));

        mockMvc.perform(get("/history/intraday").with(user("alex")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2026-10-16"))
                .andExpect(jsonPath("$.points[0].totalEur").value(109000.00));
        verify(getIntradayHistory, never()).intraday(any(), any());
    }
}
