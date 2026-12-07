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
package org.apache.fineract.portfolio.loanaccount.rediscount.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransaction;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionToRepaymentScheduleMapping;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.springframework.stereotype.Component;

@Component
public class LoanRediscountInterestSplitCalculator {

    public record InterestSplit(BigDecimal fundedInterest, BigDecimal intermediationInterest) {
    }

    public InterestSplit computeSplit(final Loan loan, final LoanTransaction txn, final List<LoanRediscountRateHistory> rateHistory) {
        if (loan == null || !loan.isRediscounted() || txn == null || txn.getInterestPortion() == null
                || txn.getInterestPortion().compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }

        final int scale = loan.getCurrency() != null ? loan.getCurrency().getDigitsAfterDecimal() : 2;
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
        final MathContext mc = MoneyHelper.getMathContext();
        final BigDecimal totalInterest = txn.getInterestPortion().setScale(scale, roundingMode);

        BigDecimal rawFunded = BigDecimal.ZERO;
        BigDecimal mappedInterestSum = BigDecimal.ZERO;
        boolean hasPositiveInterestMappings = false;

        if (txn.getLoanTransactionToRepaymentScheduleMappings() != null) {
            for (final LoanTransactionToRepaymentScheduleMapping mapping : txn.getLoanTransactionToRepaymentScheduleMappings()) {
                if (mapping == null || mapping.getInterestPortion() == null
                        || mapping.getInterestPortion().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                hasPositiveInterestMappings = true;
                final BigDecimal mappingInterest = mapping.getInterestPortion();
                final LocalDate installmentFromDate = mapping.getLoanRepaymentScheduleInstallment() != null
                        && mapping.getLoanRepaymentScheduleInstallment().getFromDate() != null
                                ? mapping.getLoanRepaymentScheduleInstallment().getFromDate()
                                : txn.getTransactionDate();
                final RatePair rates = resolveRatesForDate(loan, rateHistory, installmentFromDate);
                rawFunded = rawFunded.add(computeFundedContribution(mappingInterest, rates, mc));
                mappedInterestSum = mappedInterestSum.add(mappingInterest);
            }
        }

        if (hasPositiveInterestMappings) {
            if (totalInterest.compareTo(mappedInterestSum) > 0) {
                final BigDecimal remainder = totalInterest.subtract(mappedInterestSum);
                final RatePair txnRates = resolveRatesForDate(loan, rateHistory, txn.getTransactionDate());
                rawFunded = rawFunded.add(computeFundedContribution(remainder, txnRates, mc));
            }
        } else {
            final RatePair txnRates = resolveRatesForDate(loan, rateHistory, txn.getTransactionDate());
            rawFunded = computeFundedContribution(totalInterest, txnRates, mc);
        }

        BigDecimal funded = rawFunded.setScale(scale, roundingMode);
        if (funded.compareTo(BigDecimal.ZERO) < 0) {
            funded = BigDecimal.ZERO.setScale(scale, roundingMode);
        } else if (funded.compareTo(totalInterest) > 0) {
            funded = totalInterest;
        }
        final BigDecimal intermediation = totalInterest.subtract(funded);
        return new InterestSplit(funded, intermediation);
    }

    private BigDecimal computeFundedContribution(final BigDecimal interestAmount, final RatePair rates, final MathContext mc) {
        if (rates.fundingRate() == null || rates.fundingRate().compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        if (rates.clientRate() == null || rates.clientRate().compareTo(BigDecimal.ZERO) <= 0) {
            return interestAmount;
        }
        return interestAmount.multiply(rates.fundingRate(), mc).divide(rates.clientRate(), mc);
    }

    private RatePair resolveRatesForDate(final Loan loan, final List<LoanRediscountRateHistory> rateHistory, final LocalDate targetDate) {
        if (rateHistory != null && !rateHistory.isEmpty() && targetDate != null) {
            LoanRediscountRateHistory matched = null;
            for (final LoanRediscountRateHistory entry : rateHistory) {
                if (entry == null || entry.getEffectiveFromDate() == null) {
                    continue;
                }
                if (!entry.getEffectiveFromDate().isAfter(targetDate)
                        && (matched == null || !entry.getEffectiveFromDate().isBefore(matched.getEffectiveFromDate()))) {
                    matched = entry;
                }
            }
            if (matched != null) {
                return new RatePair(matched.getFundingAnnualRate(), matched.getClientAnnualRate());
            }
        }
        final BigDecimal fallbackClientRate = loan.getLoanRepaymentScheduleDetail() != null
                ? loan.getLoanRepaymentScheduleDetail().getAnnualNominalInterestRate()
                : null;
        return new RatePair(loan.getRediscountFundingRate(), fallbackClientRate);
    }

    private record RatePair(BigDecimal fundingRate, BigDecimal clientRate) {
    }
}
