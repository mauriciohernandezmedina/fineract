/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.portfolio.loanaccount.rediscount.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

@Entity
@Table(name = "m_loan_rediscount_rate_history")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanRediscountRateHistory extends AbstractPersistableCustom<Long> {

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Column(name = "effective_from_date", nullable = false)
    private LocalDate effectiveFromDate;

    @Column(name = "funding_annual_rate", scale = 6, precision = 19, nullable = false)
    private BigDecimal fundingAnnualRate;

    @Column(name = "client_annual_rate", scale = 6, precision = 19, nullable = false)
    private BigDecimal clientAnnualRate;

    @Column(name = "pass_to_client", nullable = false)
    private boolean passToClient;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_on_utc", nullable = false)
    private OffsetDateTime createdOnUtc;

    private LoanRediscountRateHistory(final Long loanId, final LocalDate effectiveFromDate, final BigDecimal fundingAnnualRate,
            final BigDecimal clientAnnualRate, final boolean passToClient, final Long createdBy, final OffsetDateTime createdOnUtc) {
        this.loanId = loanId;
        this.effectiveFromDate = effectiveFromDate;
        this.fundingAnnualRate = fundingAnnualRate;
        this.clientAnnualRate = clientAnnualRate;
        this.passToClient = passToClient;
        this.createdBy = createdBy;
        this.createdOnUtc = createdOnUtc != null ? createdOnUtc : OffsetDateTime.now(ZoneOffset.UTC);
    }

    public static LoanRediscountRateHistory createNew(final Long loanId, final LocalDate effectiveFromDate,
            final BigDecimal fundingAnnualRate, final BigDecimal clientAnnualRate, final boolean passToClient, final Long createdBy,
            final OffsetDateTime createdOnUtc) {
        return new LoanRediscountRateHistory(loanId, effectiveFromDate, fundingAnnualRate, clientAnnualRate, passToClient, createdBy,
                createdOnUtc);
    }

    @PrePersist
    void ensureCreatedOnUtc() {
        if (this.createdOnUtc == null) {
            this.createdOnUtc = OffsetDateTime.now(ZoneOffset.UTC);
        }
    }
}
