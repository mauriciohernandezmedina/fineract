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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.apache.fineract.infrastructure.core.domain.AbstractPersistableCustom;

@Entity
@Table(name = "m_loan_rediscount_installment", uniqueConstraints = {
        @UniqueConstraint(columnNames = { "obligation_id", "installment_number" }) })
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LoanRediscountInstallment extends AbstractPersistableCustom<Long> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "obligation_id", nullable = false)
    private LoanRediscountObligation obligation;

    @Column(name = "installment_number", nullable = false)
    private Integer installmentNumber;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "principal_amount", scale = 6, precision = 19, nullable = false)
    private BigDecimal principalAmount;

    @Column(name = "principal_completed_derived", scale = 6, precision = 19, nullable = false)
    private BigDecimal principalCompletedDerived = BigDecimal.ZERO;

    @Column(name = "interest_charged", scale = 6, precision = 19, nullable = false)
    private BigDecimal interestCharged;

    @Column(name = "interest_completed_derived", scale = 6, precision = 19, nullable = false)
    private BigDecimal interestCompletedDerived = BigDecimal.ZERO;

    @Column(name = "funding_annual_rate", scale = 6, precision = 19, nullable = false)
    private BigDecimal fundingAnnualRate;

    @Column(name = "obligations_met", nullable = false)
    private boolean obligationsMet = false;

    @Column(name = "obligations_met_on_date")
    private LocalDate obligationsMetOnDate;

    private LoanRediscountInstallment(final LoanRediscountObligation obligation, final Integer installmentNumber, final LocalDate fromDate,
            final LocalDate dueDate, final BigDecimal principalAmount, final BigDecimal interestCharged,
            final BigDecimal fundingAnnualRate) {
        this.obligation = obligation;
        this.installmentNumber = installmentNumber;
        this.fromDate = fromDate;
        this.dueDate = dueDate;
        this.principalAmount = nonNull(principalAmount);
        this.principalCompletedDerived = BigDecimal.ZERO;
        this.interestCharged = nonNull(interestCharged);
        this.interestCompletedDerived = BigDecimal.ZERO;
        this.fundingAnnualRate = nonNull(fundingAnnualRate);
        this.obligationsMet = this.principalAmount.compareTo(BigDecimal.ZERO) == 0 && this.interestCharged.compareTo(BigDecimal.ZERO) == 0;
    }

    public static LoanRediscountInstallment createNew(final LoanRediscountObligation obligation, final Integer installmentNumber,
            final LocalDate fromDate, final LocalDate dueDate, final BigDecimal principalAmount, final BigDecimal interestCharged,
            final BigDecimal fundingAnnualRate) {
        return new LoanRediscountInstallment(obligation, installmentNumber, fromDate, dueDate, principalAmount, interestCharged,
                fundingAnnualRate);
    }

    public BigDecimal getPrincipalOutstanding() {
        return nonNull(this.principalAmount).subtract(nonNull(this.principalCompletedDerived)).max(BigDecimal.ZERO);
    }

    public BigDecimal getInterestOutstanding() {
        return nonNull(this.interestCharged).subtract(nonNull(this.interestCompletedDerived)).max(BigDecimal.ZERO);
    }

    public BigDecimal getTotalDue() {
        return nonNull(this.principalAmount).add(nonNull(this.interestCharged));
    }

    public BigDecimal getTotalOutstanding() {
        return getPrincipalOutstanding().add(getInterestOutstanding());
    }

    public void applyPayment(final BigDecimal principalPaid, final BigDecimal interestPaid, final LocalDate paymentDate) {
        if (principalPaid != null && principalPaid.compareTo(BigDecimal.ZERO) > 0) {
            this.principalCompletedDerived = nonNull(this.principalCompletedDerived).add(principalPaid);
        }
        if (interestPaid != null && interestPaid.compareTo(BigDecimal.ZERO) > 0) {
            this.interestCompletedDerived = nonNull(this.interestCompletedDerived).add(interestPaid);
        }
        refreshObligationsMet(paymentDate);
    }

    public void refreshObligationsMet(final LocalDate paymentDate) {
        if (getPrincipalOutstanding().compareTo(BigDecimal.ZERO) == 0 && getInterestOutstanding().compareTo(BigDecimal.ZERO) == 0) {
            this.obligationsMet = true;
            if (this.obligationsMetOnDate == null && paymentDate != null) {
                this.obligationsMetOnDate = paymentDate;
            }
        } else {
            this.obligationsMet = false;
            this.obligationsMetOnDate = null;
        }
    }

    public void resetCompleted() {
        this.principalCompletedDerived = BigDecimal.ZERO;
        this.interestCompletedDerived = BigDecimal.ZERO;
        this.obligationsMet = false;
        this.obligationsMetOnDate = null;
    }

    private static BigDecimal nonNull(final BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
