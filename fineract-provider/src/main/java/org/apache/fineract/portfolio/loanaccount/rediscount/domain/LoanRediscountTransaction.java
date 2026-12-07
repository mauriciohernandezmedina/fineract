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
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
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
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;
import org.apache.fineract.portfolio.paymentdetail.domain.PaymentDetail;

@Entity
@Table(name = "m_loan_rediscount_transaction")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanRediscountTransaction extends AbstractPersistableCustom<Long> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "obligation_id", nullable = false)
    private LoanRediscountObligation obligation;

    @Column(name = "transaction_type_enum", nullable = false)
    private Integer transactionTypeEnum;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Column(name = "amount", scale = 6, precision = 19, nullable = false)
    private BigDecimal amount;

    @Column(name = "principal_portion", scale = 6, precision = 19, nullable = false)
    private BigDecimal principalPortion = BigDecimal.ZERO;

    @Column(name = "interest_portion", scale = 6, precision = 19, nullable = false)
    private BigDecimal interestPortion = BigDecimal.ZERO;

    @Column(name = "outstanding_loan_balance_derived", scale = 6, precision = 19, nullable = false)
    private BigDecimal outstandingLoanBalanceDerived = BigDecimal.ZERO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_detail_id")
    private PaymentDetail paymentDetail;

    @Column(name = "journal_transaction_id", length = 60)
    private String journalTransactionId;

    @Column(name = "batch_reference", length = 100)
    private String batchReference;

    @Column(name = "recalculation_strategy", length = 30)
    private String recalculationStrategy;

    @Column(name = "is_reversed", nullable = false)
    private boolean reversed = false;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "created_on_utc", nullable = false)
    private OffsetDateTime createdOnUtc;

    private LoanRediscountTransaction(final LoanRediscountObligation obligation, final LoanRediscountTransactionType transactionType,
            final LocalDate transactionDate, final BigDecimal amount, final BigDecimal principalPortion, final BigDecimal interestPortion,
            final BigDecimal outstandingLoanBalanceDerived, final PaymentDetail paymentDetail, final String batchReference,
            final String recalculationStrategy, final String note) {
        this.obligation = obligation;
        this.transactionTypeEnum = transactionType.getValue();
        this.transactionDate = transactionDate;
        this.amount = nonNull(amount);
        this.principalPortion = nonNull(principalPortion);
        this.interestPortion = nonNull(interestPortion);
        this.outstandingLoanBalanceDerived = nonNull(outstandingLoanBalanceDerived);
        this.paymentDetail = paymentDetail;
        this.batchReference = StringUtils.trimToNull(batchReference);
        this.recalculationStrategy = StringUtils.trimToNull(recalculationStrategy);
        this.reversed = false;
        this.note = StringUtils.trimToNull(note);
        this.createdOnUtc = OffsetDateTime.now(ZoneOffset.UTC);
    }

    public static LoanRediscountTransaction createNew(final LoanRediscountObligation obligation,
            final LoanRediscountTransactionType transactionType, final LocalDate transactionDate, final BigDecimal amount,
            final BigDecimal principalPortion, final BigDecimal interestPortion, final BigDecimal outstandingLoanBalanceDerived,
            final PaymentDetail paymentDetail, final String batchReference, final String recalculationStrategy, final String note) {
        return new LoanRediscountTransaction(obligation, transactionType, transactionDate, amount, principalPortion, interestPortion,
                outstandingLoanBalanceDerived, paymentDetail, batchReference, recalculationStrategy, note);
    }

    public LoanRediscountTransactionType getTransactionType() {
        return LoanRediscountTransactionType.fromInt(this.transactionTypeEnum);
    }

    public boolean isNotReversed() {
        return !this.reversed;
    }

    @PrePersist
    void ensureCreatedOnUtc() {
        if (this.createdOnUtc == null) {
            this.createdOnUtc = OffsetDateTime.now(ZoneOffset.UTC);
        }
    }

    private static BigDecimal nonNull(final BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
