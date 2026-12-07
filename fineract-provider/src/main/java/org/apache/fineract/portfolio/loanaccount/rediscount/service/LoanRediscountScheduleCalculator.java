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
import java.time.Year;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.common.domain.DaysInYearType;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountPrepaymentStrategy;
import org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.springframework.stereotype.Component;

@Component
public class LoanRediscountScheduleCalculator {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal MONTHS_IN_YEAR = BigDecimal.valueOf(12);
    private static final BigDecimal WEEKS_IN_YEAR = BigDecimal.valueOf(52);

    public BigDecimal calculateInstallmentInterest(final Loan loan, final BigDecimal balance, final BigDecimal fundingAnnualRate,
            final LocalDate fromDate, final LocalDate dueDate) {
        final int scale = resolveScale(loan);
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
        if (balance == null || balance.compareTo(BigDecimal.ZERO) <= 0 || fundingAnnualRate == null
                || fundingAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(scale, roundingMode);
        }

        final MathContext mc = MoneyHelper.getMathContext();
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);
        final InterestCalculationPeriodMethod calcMethod = detail != null && detail.getInterestCalculationPeriodMethod() != null
                ? detail.getInterestCalculationPeriodMethod()
                : InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD;
        final PeriodFrequencyType frequency = detail != null && detail.getRepaymentPeriodFrequencyType() != null
                ? detail.getRepaymentPeriodFrequencyType()
                : PeriodFrequencyType.MONTHS;
        final int repayEvery = detail != null && detail.getRepayEvery() != null ? detail.getRepayEvery() : 1;

        final BigDecimal rateFraction = fundingAnnualRate.divide(ONE_HUNDRED, mc);
        final BigDecimal rawInterest;

        if (calcMethod.isSameAsRepaymentPeriod() && (frequency == PeriodFrequencyType.MONTHS || frequency == PeriodFrequencyType.WEEKS
                || frequency == PeriodFrequencyType.YEARS)) {
            final BigDecimal periodFraction = switch (frequency) {
                case MONTHS -> BigDecimal.valueOf(repayEvery).divide(MONTHS_IN_YEAR, mc);
                case WEEKS -> BigDecimal.valueOf(repayEvery).divide(WEEKS_IN_YEAR, mc);
                case YEARS -> BigDecimal.valueOf(repayEvery);
                default -> BigDecimal.ZERO;
            };
            rawInterest = balance.multiply(rateFraction, mc).multiply(periodFraction, mc);
        } else {
            final long days = fromDate != null && dueDate != null ? Math.max(0L, ChronoUnit.DAYS.between(fromDate, dueDate)) : 0L;
            final int daysInYear = resolveDaysInYear(detail, fromDate);
            rawInterest = balance.multiply(rateFraction, mc).multiply(BigDecimal.valueOf(days), mc).divide(BigDecimal.valueOf(daysInYear),
                    mc);
        }

        return rawInterest.setScale(scale, roundingMode);
    }

    public List<LoanRediscountInstallment> buildInitialMirrorInstallments(final Loan loan, final LoanRediscountObligation obligation,
            final BigDecimal fundingAnnualRate) {
        final MonetaryCurrency currency = loan.getCurrency();
        final List<LoanRepaymentScheduleInstallment> clientInstallments = loan.getRepaymentScheduleInstallments().stream()
                .filter(inst -> !inst.isDownPayment() && !inst.isAdditional())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber)).toList();

        final List<LoanRediscountInstallment> result = new ArrayList<>(clientInstallments.size());
        BigDecimal runningBalance = nonNull(obligation.getPrincipalAmount());

        for (final LoanRepaymentScheduleInstallment clientInst : clientInstallments) {
            final BigDecimal principal = clientInst.getPrincipal(currency).getAmount();
            final BigDecimal interest = calculateInstallmentInterest(loan, runningBalance, fundingAnnualRate, clientInst.getFromDate(),
                    clientInst.getDueDate());
            final LoanRediscountInstallment mirror = LoanRediscountInstallment.createNew(obligation, clientInst.getInstallmentNumber(),
                    clientInst.getFromDate(), clientInst.getDueDate(), principal, interest, fundingAnnualRate);
            result.add(mirror);
            runningBalance = runningBalance.subtract(principal).max(BigDecimal.ZERO);
        }
        return result;
    }

    public void recalculateAfterPrepayment(final LoanRediscountObligation obligation, final Loan loan, final BigDecimal extraPrincipalPaid,
            final LoanRediscountPrepaymentStrategy strategy) {
        final int scale = resolveScale(loan);
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
        final MathContext mc = MoneyHelper.getMathContext();

        final List<LoanRediscountInstallment> pending = obligation.getInstallments().stream().filter(inst -> !inst.isObligationsMet())
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();

        if (pending.isEmpty()) {
            return;
        }

        final BigDecimal newOutstandingPrincipal = nonNull(obligation.getPrincipalOutstanding()).max(BigDecimal.ZERO);
        if (newOutstandingPrincipal.compareTo(BigDecimal.ZERO) == 0) {
            final LocalDate closedDate = DateUtils.getBusinessLocalDate();
            for (final LoanRediscountInstallment inst : pending) {
                inst.setPrincipalAmount(nonNull(inst.getPrincipalCompletedDerived()));
                inst.setInterestCharged(nonNull(inst.getInterestCompletedDerived()));
                inst.setObligationsMet(true);
                if (inst.getObligationsMetOnDate() == null) {
                    inst.setObligationsMetOnDate(closedDate);
                }
            }
            return;
        }

        switch (strategy) {
            case SYNC_CLIENT_SCHEDULE -> applySyncClientSchedule(pending, loan, newOutstandingPrincipal, scale, roundingMode);
            case REDUCE_TERM -> applyReduceTerm(pending, extraPrincipalPaid, newOutstandingPrincipal, scale, roundingMode);
            case REDUCE_INSTALLMENT -> applyReduceInstallment(pending, newOutstandingPrincipal, scale, roundingMode, mc);
        }

        recalculatePendingInterests(pending, loan, newOutstandingPrincipal);
    }

    public void recalculatePendingInterests(final List<LoanRediscountInstallment> pendingInstallments, final Loan loan,
            final BigDecimal startingBalance) {
        BigDecimal runningBalance = nonNull(startingBalance).max(BigDecimal.ZERO);
        for (final LoanRediscountInstallment inst : pendingInstallments) {
            if (inst.isObligationsMet()) {
                continue;
            }
            final BigDecimal calculatedInterest = calculateInstallmentInterest(loan, runningBalance, inst.getFundingAnnualRate(),
                    inst.getFromDate(), inst.getDueDate());
            final BigDecimal minInterest = nonNull(inst.getInterestCompletedDerived());
            inst.setInterestCharged(calculatedInterest.max(minInterest));
            inst.refreshObligationsMet(null);
            runningBalance = runningBalance.subtract(inst.getPrincipalOutstanding()).max(BigDecimal.ZERO);
        }
    }

    private void applySyncClientSchedule(final List<LoanRediscountInstallment> pending, final Loan loan,
            final BigDecimal newOutstandingPrincipal, final int scale, final RoundingMode roundingMode) {
        final MonetaryCurrency currency = loan.getCurrency();
        final List<BigDecimal> clientPendingPrincipals = loan.getRepaymentScheduleInstallments().stream()
                .filter(ci -> !ci.isDownPayment() && !ci.isAdditional() && !ci.isObligationsMet())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber))
                .map(ci -> ci.getPrincipalOutstanding(currency).getAmount()).toList();

        final int count = pending.size();
        final List<BigDecimal> allocated = new ArrayList<>(count);
        BigDecimal sum = BigDecimal.ZERO;

        for (int i = 0; i < count; i++) {
            BigDecimal share = i < clientPendingPrincipals.size() ? nonNull(clientPendingPrincipals.get(i)) : BigDecimal.ZERO;
            share = share.setScale(scale, roundingMode);
            allocated.add(share);
            sum = sum.add(share);
        }

        if (clientPendingPrincipals.size() > count) {
            BigDecimal overflow = BigDecimal.ZERO;
            for (int i = count; i < clientPendingPrincipals.size(); i++) {
                overflow = overflow.add(nonNull(clientPendingPrincipals.get(i)));
            }
            final int lastIdx = count - 1;
            final BigDecimal updatedLast = allocated.get(lastIdx).add(overflow).setScale(scale, roundingMode);
            allocated.set(lastIdx, updatedLast);
            sum = sum.add(overflow.setScale(scale, roundingMode));
        }

        adjustAllocatedSum(allocated, sum, newOutstandingPrincipal, scale, roundingMode);
        applyAllocatedPrincipals(pending, allocated, scale, roundingMode);
    }

    private void applyReduceTerm(final List<LoanRediscountInstallment> pending, final BigDecimal extraPrincipalPaid,
            final BigDecimal newOutstandingPrincipal, final int scale, final RoundingMode roundingMode) {
        final int count = pending.size();
        final List<BigDecimal> allocated = new ArrayList<>(count);
        BigDecimal sum = BigDecimal.ZERO;
        for (final LoanRediscountInstallment inst : pending) {
            final BigDecimal out = inst.getPrincipalOutstanding();
            allocated.add(out);
            sum = sum.add(out);
        }

        BigDecimal toReduce = nonNull(extraPrincipalPaid).max(BigDecimal.ZERO);
        for (int i = count - 1; i >= 0 && toReduce.compareTo(BigDecimal.ZERO) > 0; i--) {
            final BigDecimal current = allocated.get(i);
            final BigDecimal reduction = toReduce.min(current);
            allocated.set(i, current.subtract(reduction));
            sum = sum.subtract(reduction);
            toReduce = toReduce.subtract(reduction);
        }

        adjustAllocatedSum(allocated, sum, newOutstandingPrincipal, scale, roundingMode);
        applyAllocatedPrincipals(pending, allocated, scale, roundingMode);
    }

    private void applyReduceInstallment(final List<LoanRediscountInstallment> pending, final BigDecimal newOutstandingPrincipal,
            final int scale, final RoundingMode roundingMode, final MathContext mc) {
        final int count = pending.size();
        final BigDecimal totalPrevOutstanding = pending.stream().map(LoanRediscountInstallment::getPrincipalOutstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        final List<BigDecimal> allocated = new ArrayList<>(count);
        BigDecimal allocatedSum = BigDecimal.ZERO;

        for (int i = 0; i < count; i++) {
            final BigDecimal newShare;
            if (i == count - 1) {
                newShare = newOutstandingPrincipal.subtract(allocatedSum).max(BigDecimal.ZERO).setScale(scale, roundingMode);
            } else if (totalPrevOutstanding.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal raw = newOutstandingPrincipal.multiply(pending.get(i).getPrincipalOutstanding(), mc)
                        .divide(totalPrevOutstanding, mc).setScale(scale, roundingMode);
                if (allocatedSum.add(raw).compareTo(newOutstandingPrincipal) > 0) {
                    raw = newOutstandingPrincipal.subtract(allocatedSum).max(BigDecimal.ZERO);
                }
                newShare = raw;
            } else {
                newShare = BigDecimal.ZERO.setScale(scale, roundingMode);
            }
            allocated.add(newShare);
            allocatedSum = allocatedSum.add(newShare);
        }

        applyAllocatedPrincipals(pending, allocated, scale, roundingMode);
    }

    private void adjustAllocatedSum(final List<BigDecimal> allocated, final BigDecimal currentSum, final BigDecimal targetSum,
            final int scale, final RoundingMode roundingMode) {
        BigDecimal diff = targetSum.subtract(currentSum);
        if (diff.compareTo(BigDecimal.ZERO) == 0 || allocated.isEmpty()) {
            return;
        }
        if (diff.compareTo(BigDecimal.ZERO) > 0) {
            int targetIdx = allocated.size() - 1;
            for (int i = allocated.size() - 1; i >= 0; i--) {
                if (allocated.get(i).compareTo(BigDecimal.ZERO) > 0) {
                    targetIdx = i;
                    break;
                }
            }
            allocated.set(targetIdx, allocated.get(targetIdx).add(diff).setScale(scale, roundingMode));
        } else {
            BigDecimal excess = diff.abs();
            for (int i = allocated.size() - 1; i >= 0 && excess.compareTo(BigDecimal.ZERO) > 0; i--) {
                final BigDecimal current = allocated.get(i);
                final BigDecimal cut = excess.min(current);
                allocated.set(i, current.subtract(cut).setScale(scale, roundingMode));
                excess = excess.subtract(cut);
            }
        }
    }

    private void applyAllocatedPrincipals(final List<LoanRediscountInstallment> pending, final List<BigDecimal> allocated, final int scale,
            final RoundingMode roundingMode) {
        final LocalDate businessDate = DateUtils.getBusinessLocalDate();
        for (int i = 0; i < pending.size(); i++) {
            final LoanRediscountInstallment inst = pending.get(i);
            final BigDecimal newOut = allocated.get(i).setScale(scale, roundingMode);
            inst.setPrincipalAmount(nonNull(inst.getPrincipalCompletedDerived()).add(newOut));
            if (newOut.compareTo(BigDecimal.ZERO) == 0 && nonNull(inst.getPrincipalCompletedDerived()).compareTo(BigDecimal.ZERO) == 0
                    && nonNull(inst.getInterestCompletedDerived()).compareTo(BigDecimal.ZERO) == 0) {
                inst.setInterestCharged(BigDecimal.ZERO.setScale(scale, roundingMode));
                inst.setObligationsMet(true);
                if (inst.getObligationsMetOnDate() == null) {
                    inst.setObligationsMetOnDate(businessDate);
                }
            }
        }
    }

    private LoanProductRelatedDetail resolveLoanDetail(final Loan loan) {
        if (loan.getLoanRepaymentScheduleDetail() != null) {
            return loan.getLoanRepaymentScheduleDetail();
        }
        return loan.getLoanProduct() != null ? loan.getLoanProduct().getLoanProductRelatedDetail() : null;
    }

    private int resolveDaysInYear(final LoanProductRelatedDetail detail, final LocalDate fromDate) {
        final DaysInYearType type = detail != null && detail.getDaysInYearType() != null
                ? DaysInYearType.fromInt(detail.getDaysInYearType())
                : DaysInYearType.DAYS_365;
        return switch (type) {
            case DAYS_360 -> 360;
            case DAYS_364 -> 364;
            case DAYS_365 -> 365;
            case ACTUAL, INVALID -> fromDate != null && Year.isLeap(fromDate.getYear()) ? 366 : 365;
        };
    }

    private int resolveScale(final Loan loan) {
        return loan != null && loan.getCurrency() != null ? loan.getCurrency().getDigitsAfterDecimal() : 2;
    }

    private static BigDecimal nonNull(final BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
