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
package org.apache.fineract.portfolio.loanaccount.prepayment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

@Entity
@Table(name = "m_loan_extraordinary_prepayment")
@Getter
@NoArgsConstructor
public class LoanExtraordinaryPrepayment extends AbstractPersistableCustom<Long> {

    @Column(name = "loan_id", nullable = false)
    private Long loanId;

    @Column(name = "loan_transaction_id", nullable = false, unique = true)
    private Long loanTransactionId;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "strategy", nullable = false, length = 30)
    private LoanExtraordinaryPrepaymentStrategy strategy;

    @Column(name = "target_installment_number", nullable = false)
    private Integer targetInstallmentNumber;

    @Column(name = "extra_principal_amount", nullable = false, scale = 6, precision = 19)
    private BigDecimal extraPrincipalAmount;

    @Column(name = "previous_expected_maturity_date")
    private LocalDate previousExpectedMaturityDate;

    @Column(name = "previous_schedule_snapshot", nullable = false, columnDefinition = "TEXT")
    private String previousScheduleSnapshot;

    @Column(name = "is_reversed", nullable = false)
    private boolean reversed;

    @Column(name = "reversed_on_date")
    private LocalDate reversedOnDate;

    @Column(name = "created_on_utc", nullable = false)
    private OffsetDateTime createdOnUtc;

    public static LoanExtraordinaryPrepayment create(final Long loanId, final Long loanTransactionId, final LocalDate transactionDate,
            final LoanExtraordinaryPrepaymentStrategy strategy, final Integer targetInstallmentNumber,
            final BigDecimal extraPrincipalAmount, final LocalDate previousExpectedMaturityDate, final String previousScheduleSnapshot) {
        final LoanExtraordinaryPrepayment entity = new LoanExtraordinaryPrepayment();
        entity.loanId = loanId;
        entity.loanTransactionId = loanTransactionId;
        entity.transactionDate = transactionDate;
        entity.strategy = strategy;
        entity.targetInstallmentNumber = targetInstallmentNumber;
        entity.extraPrincipalAmount = extraPrincipalAmount;
        entity.previousExpectedMaturityDate = previousExpectedMaturityDate;
        entity.previousScheduleSnapshot = previousScheduleSnapshot;
        entity.reversed = false;
        entity.reversedOnDate = null;
        entity.createdOnUtc = OffsetDateTime.now(ZoneOffset.UTC);
        return entity;
    }

    public void markReversed(final LocalDate reversedOnDate) {
        this.reversed = true;
        this.reversedOnDate = reversedOnDate;
    }
}
