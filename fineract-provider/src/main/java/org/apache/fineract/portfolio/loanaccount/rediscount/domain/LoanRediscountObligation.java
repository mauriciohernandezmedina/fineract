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

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;
import org.apache.fineract.portfolio.fund.domain.Fund;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;

@Entity
@Table(name = "m_loan_rediscount_obligation")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanRediscountObligation extends AbstractPersistableCustom<Long> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "loan_id", nullable = false, unique = true)
    private Loan loan;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fund_id")
    private Fund fund;

    @Column(name = "status_enum", nullable = false)
    private Integer statusEnum;

    @Enumerated(EnumType.STRING)
    @Column(name = "activation_mode", nullable = false, length = 30)
    private LoanRediscountActivationMode activationMode;

    @Column(name = "activated_on_date")
    private LocalDate activatedOnDate;

    @Column(name = "principal_amount", scale = 6, precision = 19, nullable = false)
    private BigDecimal principalAmount;

    @Column(name = "principal_paid", scale = 6, precision = 19, nullable = false)
    private BigDecimal principalPaid = BigDecimal.ZERO;

    @Column(name = "principal_outstanding", scale = 6, precision = 19, nullable = false)
    private BigDecimal principalOutstanding;

    @Column(name = "interest_charged", scale = 6, precision = 19, nullable = false)
    private BigDecimal interestCharged = BigDecimal.ZERO;

    @Column(name = "interest_paid", scale = 6, precision = 19, nullable = false)
    private BigDecimal interestPaid = BigDecimal.ZERO;

    @Column(name = "interest_outstanding", scale = 6, precision = 19, nullable = false)
    private BigDecimal interestOutstanding = BigDecimal.ZERO;

    @Column(name = "current_funding_rate", scale = 6, precision = 19, nullable = false)
    private BigDecimal currentFundingRate;

    @Column(name = "activation_journal_tx_id", length = 60)
    private String activationJournalTxId;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version = 0;

    @OrderBy("installmentNumber ASC")
    @OneToMany(mappedBy = "obligation", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<LoanRediscountInstallment> installments = new ArrayList<>();

    @OrderBy("transactionDate ASC, id ASC")
    @OneToMany(mappedBy = "obligation", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<LoanRediscountTransaction> transactions = new ArrayList<>();

    private LoanRediscountObligation(final Loan loan, final Fund fund, final LoanRediscountObligationStatus status,
            final LoanRediscountActivationMode activationMode, final LocalDate activatedOnDate, final BigDecimal principalAmount,
            final BigDecimal currentFundingRate) {
        this.loan = loan;
        this.fund = fund;
        this.statusEnum = status.getValue();
        this.activationMode = activationMode;
        this.activatedOnDate = activatedOnDate;
        this.principalAmount = principalAmount != null ? principalAmount : BigDecimal.ZERO;
        this.principalPaid = BigDecimal.ZERO;
        this.principalOutstanding = this.principalAmount;
        this.interestCharged = BigDecimal.ZERO;
        this.interestPaid = BigDecimal.ZERO;
        this.interestOutstanding = BigDecimal.ZERO;
        this.currentFundingRate = currentFundingRate;
    }

    public static LoanRediscountObligation createNew(final Loan loan, final Fund fund, final LoanRediscountObligationStatus status,
            final LoanRediscountActivationMode activationMode, final LocalDate activatedOnDate, final BigDecimal principalAmount,
            final BigDecimal currentFundingRate) {
        return new LoanRediscountObligation(loan, fund, status, activationMode, activatedOnDate, principalAmount, currentFundingRate);
    }

    public LoanRediscountObligationStatus getStatus() {
        return LoanRediscountObligationStatus.fromInt(this.statusEnum);
    }

    public boolean isPendingActivation() {
        return getStatus().isPendingActivation();
    }

    public boolean isActive() {
        return getStatus().isActive();
    }

    public boolean isClosed() {
        return getStatus().isClosed();
    }

    public boolean isCancelled() {
        return getStatus().isCancelled();
    }

    public void recomputeDerivedTotals() {
        BigDecimal sumPrincipalOutstanding = BigDecimal.ZERO;
        BigDecimal sumInterestCharged = BigDecimal.ZERO;
        BigDecimal sumInterestPaid = BigDecimal.ZERO;
        BigDecimal sumInterestOutstanding = BigDecimal.ZERO;

        for (final LoanRediscountInstallment inst : this.installments) {
            sumPrincipalOutstanding = sumPrincipalOutstanding.add(inst.getPrincipalOutstanding());
            sumInterestCharged = sumInterestCharged.add(nonNull(inst.getInterestCharged()));
            sumInterestPaid = sumInterestPaid.add(nonNull(inst.getInterestCompletedDerived()));
            sumInterestOutstanding = sumInterestOutstanding.add(inst.getInterestOutstanding());
        }

        final BigDecimal basePrincipal = nonNull(this.principalAmount);
        this.principalOutstanding = sumPrincipalOutstanding.max(BigDecimal.ZERO);
        this.principalPaid = basePrincipal.subtract(this.principalOutstanding).max(BigDecimal.ZERO);
        this.interestCharged = sumInterestCharged;
        this.interestPaid = sumInterestPaid;
        this.interestOutstanding = sumInterestOutstanding.max(BigDecimal.ZERO);

        final LoanRediscountObligationStatus currentStatus = getStatus();
        if (!currentStatus.isPendingActivation() && !currentStatus.isCancelled()) {
            if (this.principalOutstanding.compareTo(BigDecimal.ZERO) == 0 && this.interestOutstanding.compareTo(BigDecimal.ZERO) == 0) {
                this.statusEnum = LoanRediscountObligationStatus.CLOSED.getValue();
            } else if (currentStatus.isClosed()) {
                this.statusEnum = LoanRediscountObligationStatus.ACTIVE.getValue();
            }
        }
    }

    private static BigDecimal nonNull(final BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
