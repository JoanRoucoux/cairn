package com.roucoux.cairn.adapter.persistence.entity;

import com.roucoux.cairn.domain.model.AlertState;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "alert_state")
public class AlertStateEntity {

    public static final short SINGLE_ROW_ID = 1;

    @Id
    private short id;

    @Column(name = "last_evaluated_at", nullable = false)
    private Instant lastEvaluatedAt;

    @Column(name = "peak_eur", nullable = false, precision = 19, scale = 4)
    private BigDecimal peakEur;

    @Column(name = "peak_at", nullable = false)
    private Instant peakAt;

    @Column(name = "drawdown_tier", nullable = false)
    private int drawdownTier;

    @Column(name = "record_notified_on")
    private LocalDate recordNotifiedOn;

    @Column(name = "day", nullable = false)
    private LocalDate day;

    @Column(name = "day_up_tier", nullable = false)
    private int dayUpTier;

    @Column(name = "day_down_tier", nullable = false)
    private int dayDownTier;

    @Column(name = "last_adjusted_at")
    private Instant lastAdjustedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AlertStateEntity() {}

    public static AlertStateEntity fromDomain(AlertState state) {
        AlertStateEntity entity = new AlertStateEntity();
        entity.id = SINGLE_ROW_ID;
        entity.lastEvaluatedAt = state.lastEvaluatedAt();
        entity.peakEur = state.peak();
        entity.peakAt = state.peakAt();
        entity.drawdownTier = state.drawdownTier();
        entity.recordNotifiedOn = state.recordNotifiedOn();
        entity.day = state.day();
        entity.dayUpTier = state.dayUpTier();
        entity.dayDownTier = state.dayDownTier();
        entity.lastAdjustedAt = state.lastAdjustedAt();
        entity.updatedAt = Instant.now();
        return entity;
    }

    public AlertState toDomain() {
        return new AlertState(
                lastEvaluatedAt,
                peakEur,
                peakAt,
                drawdownTier,
                recordNotifiedOn,
                day,
                dayUpTier,
                dayDownTier,
                lastAdjustedAt);
    }
}
