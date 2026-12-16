package com.roucoux.cairn.adapter.persistence.entity;

import com.roucoux.cairn.domain.model.PriceSource;
import com.roucoux.cairn.domain.model.Quote;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "quotes")
public class QuoteEntity {

    @EmbeddedId
    private QuoteId id;

    @Column(nullable = false, precision = 28, scale = 12)
    private BigDecimal price;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private PriceSource source;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    @Column(name = "first_fetched_at", nullable = false)
    private Instant firstFetchedAt;

    protected QuoteEntity() {}

    public Quote toDomain() {
        return new Quote(id.instrumentId(), id.asOf(), price, currency, source, fetchedAt, firstFetchedAt);
    }
}
