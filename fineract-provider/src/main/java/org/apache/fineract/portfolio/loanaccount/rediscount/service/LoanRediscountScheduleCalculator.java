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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.calendar.service.CalendarUtils;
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
    private static final BigDecimal FIXED_30_DAYS = BigDecimal.valueOf(30);

    public BigDecimal calculatePeriodicRate(final Loan loan, final BigDecimal fundingAnnualRate) {
        if (fundingAnnualRate == null || fundingAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);
        final PeriodFrequencyType frequency = detail != null && detail.getRepaymentPeriodFrequencyType() != null
                ? detail.getRepaymentPeriodFrequencyType()
                : PeriodFrequencyType.MONTHS;
        final int repayEvery = detail != null && detail.getRepayEvery() != null && detail.getRepayEvery() > 0 ? detail.getRepayEvery() : 1;
        final BigDecimal annualFraction = fundingAnnualRate.divide(ONE_HUNDRED, MathContext.DECIMAL128);

        return switch (frequency) {
            case MONTHS -> annualFraction.multiply(BigDecimal.valueOf(repayEvery), MathContext.DECIMAL128).divide(MONTHS_IN_YEAR,
                    MathContext.DECIMAL128);
            case WEEKS -> annualFraction.multiply(BigDecimal.valueOf(repayEvery), MathContext.DECIMAL128).divide(WEEKS_IN_YEAR,
                    MathContext.DECIMAL128);
            case DAYS -> {
                final int daysInYear = resolveDaysInYear(detail, loan != null ? loan.getDisbursementDate() : null);
                yield annualFraction.multiply(BigDecimal.valueOf(repayEvery), MathContext.DECIMAL128).divide(BigDecimal.valueOf(daysInYear),
                        MathContext.DECIMAL128);
            }
            case YEARS -> annualFraction.multiply(BigDecimal.valueOf(repayEvery), MathContext.DECIMAL128);
            default -> annualFraction.multiply(BigDecimal.valueOf(repayEvery), MathContext.DECIMAL128).divide(MONTHS_IN_YEAR,
                    MathContext.DECIMAL128);
        };
    }

    public BigDecimal calculateLevelPayment(final BigDecimal principal, final BigDecimal periodicRate, final int numberOfInstallments,
            final int scale) {
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
        if (principal == null || principal.compareTo(BigDecimal.ZERO) <= 0 || numberOfInstallments <= 0) {
            return BigDecimal.ZERO.setScale(scale, roundingMode);
        }
        if (periodicRate == null || periodicRate.compareTo(BigDecimal.ZERO) <= 0) {
            return principal.divide(BigDecimal.valueOf(numberOfInstallments), MathContext.DECIMAL128).setScale(scale, roundingMode);
        }
        final BigDecimal onePlusR = BigDecimal.ONE.add(periodicRate, MathContext.DECIMAL128);
        final BigDecimal pow = onePlusR.pow(numberOfInstallments, MathContext.DECIMAL128);
        final BigDecimal numerator = principal.multiply(periodicRate, MathContext.DECIMAL128).multiply(pow, MathContext.DECIMAL128);
        final BigDecimal denominator = pow.subtract(BigDecimal.ONE, MathContext.DECIMAL128);
        return numerator.divide(denominator, MathContext.DECIMAL128).setScale(scale, roundingMode);
    }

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
        if (isFixed30DayPartialPeriodActive(detail) && fromDate != null && dueDate != null) {
            final BigDecimal periodFraction = calculateFixed30DayPeriodFraction(fromDate, dueDate, resolveSeedDate(loan, fromDate));
            final BigDecimal rawInterest = balance.multiply(rateFraction, mc).divide(MONTHS_IN_YEAR, mc).multiply(periodFraction, mc);
            return rawInterest.setScale(scale, roundingMode);
        }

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
        final List<LoanRepaymentScheduleInstallment> clientInstallments = loan.getRepaymentScheduleInstallments().stream()
                .filter(inst -> !inst.isDownPayment() && !inst.isAdditional())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber)).toList();

        final int count = clientInstallments.size();
        final List<LoanRediscountInstallment> result = new ArrayList<>(count);
        if (count == 0) {
            return result;
        }

        final int scale = resolveScale(loan);
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
        BigDecimal remainingBalance = nonNull(obligation.getPrincipalAmount()).setScale(scale, roundingMode);
        final BigDecimal periodicRate = calculatePeriodicRate(loan, fundingAnnualRate);
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);

        if (isFixed30DayPartialPeriodActive(detail)) {
            final boolean[] interestOnly = new boolean[count];
            int amortizingCount = 0;
            for (int i = 0; i < count; i++) {
                final boolean isZeroPrincipal = nonNull(clientInstallments.get(i).getPrincipal()).compareTo(BigDecimal.ZERO) == 0;
                interestOnly[i] = isZeroPrincipal;
                if (!isZeroPrincipal) {
                    amortizingCount++;
                }
            }
            if (amortizingCount > 0) {
                final BigDecimal pmt = calculateLevelPayment(remainingBalance, periodicRate, amortizingCount, scale);
                int amortizingRemaining = amortizingCount;
                for (int i = 0; i < count; i++) {
                    final LoanRepaymentScheduleInstallment clientInst = clientInstallments.get(i);
                    final BigDecimal interest = calculateInstallmentInterest(loan, remainingBalance, fundingAnnualRate,
                            clientInst.getFromDate(), clientInst.getDueDate());
                    final BigDecimal principal;
                    if (interestOnly[i]) {
                        principal = BigDecimal.ZERO.setScale(scale, roundingMode);
                    } else {
                        amortizingRemaining--;
                        if (amortizingRemaining == 0) {
                            principal = remainingBalance;
                        } else {
                            principal = pmt.subtract(interest).max(BigDecimal.ZERO).min(remainingBalance).setScale(scale, roundingMode);
                        }
                    }
                    final LoanRediscountInstallment mirror = LoanRediscountInstallment.createNew(obligation,
                            clientInst.getInstallmentNumber(), clientInst.getFromDate(), clientInst.getDueDate(), principal, interest,
                            fundingAnnualRate);
                    result.add(mirror);
                    remainingBalance = remainingBalance.subtract(principal).max(BigDecimal.ZERO);
                }
                return result;
            }
        }

        final BigDecimal pmt = calculateLevelPayment(remainingBalance, periodicRate, count, scale);

        for (int i = 0; i < count; i++) {
            final LoanRepaymentScheduleInstallment clientInst = clientInstallments.get(i);
            final BigDecimal interest = computePeriodicInterest(remainingBalance, periodicRate, scale, roundingMode);
            final BigDecimal principal;
            if (i == count - 1) {
                principal = remainingBalance;
            } else {
                principal = pmt.subtract(interest).max(BigDecimal.ZERO).min(remainingBalance).setScale(scale, roundingMode);
            }
            final LoanRediscountInstallment mirror = LoanRediscountInstallment.createNew(obligation, clientInst.getInstallmentNumber(),
                    clientInst.getFromDate(), clientInst.getDueDate(), principal, interest, fundingAnnualRate);
            result.add(mirror);
            remainingBalance = remainingBalance.subtract(principal).max(BigDecimal.ZERO);
        }
        return result;
    }

    /**
     * Rebuilds the base mirror schedule using the installment numbers and dates already stored on
     * {@code obligation.getInstallments()}, decoupled from {@code loan.getRepaymentScheduleInstallments()} so that
     * client-side term reductions do not corrupt mirror schedule replay on undo.
     */
    public List<LoanRediscountInstallment> buildInitialMirrorInstallmentsFromObligation(final Loan loan,
            final LoanRediscountObligation obligation, final BigDecimal fundingAnnualRate) {
        final List<LoanRediscountInstallment> existingMirror = obligation.getInstallments() == null ? List.of()
                : obligation.getInstallments().stream().sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber))
                        .toList();
        if (existingMirror.isEmpty()) {
            return buildInitialMirrorInstallments(loan, obligation, fundingAnnualRate);
        }

        final int count = existingMirror.size();
        final List<LoanRediscountInstallment> result = new ArrayList<>(count);
        final int scale = resolveScale(loan);
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();
        BigDecimal remainingBalance = nonNull(obligation.getPrincipalAmount()).setScale(scale, roundingMode);
        final BigDecimal periodicRate = calculatePeriodicRate(loan, fundingAnnualRate);
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);

        if (isFixed30DayPartialPeriodActive(detail)) {
            final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber = new HashMap<>();
            if (loan != null && loan.getRepaymentScheduleInstallments() != null) {
                for (final LoanRepaymentScheduleInstallment ci : loan.getRepaymentScheduleInstallments()) {
                    if (!ci.isDownPayment() && !ci.isAdditional() && ci.getInstallmentNumber() != null) {
                        clientByNumber.put(ci.getInstallmentNumber(), ci);
                    }
                }
            }
            final boolean[] interestOnly = new boolean[count];
            int amortizingCount = 0;
            for (int i = 0; i < count; i++) {
                final LoanRediscountInstallment m = existingMirror.get(i);
                final LoanRepaymentScheduleInstallment clientInst = clientByNumber.get(m.getInstallmentNumber());
                final boolean isZeroPrincipal = clientInst != null ? nonNull(clientInst.getPrincipal()).compareTo(BigDecimal.ZERO) == 0
                        : (i == 0 && nonNull(m.getPrincipalAmount()).compareTo(BigDecimal.ZERO) == 0);
                interestOnly[i] = isZeroPrincipal;
                if (!isZeroPrincipal) {
                    amortizingCount++;
                }
            }
            if (amortizingCount > 0) {
                final BigDecimal pmt = calculateLevelPayment(remainingBalance, periodicRate, amortizingCount, scale);
                int amortizingRemaining = amortizingCount;
                for (int i = 0; i < count; i++) {
                    final LoanRediscountInstallment baseInst = existingMirror.get(i);
                    final BigDecimal interest = calculateInstallmentInterest(loan, remainingBalance, fundingAnnualRate,
                            baseInst.getFromDate(), baseInst.getDueDate());
                    final BigDecimal principal;
                    if (interestOnly[i]) {
                        principal = BigDecimal.ZERO.setScale(scale, roundingMode);
                    } else {
                        amortizingRemaining--;
                        if (amortizingRemaining == 0) {
                            principal = remainingBalance;
                        } else {
                            principal = pmt.subtract(interest).max(BigDecimal.ZERO).min(remainingBalance).setScale(scale, roundingMode);
                        }
                    }
                    final LoanRediscountInstallment mirror = LoanRediscountInstallment.createNew(obligation,
                            baseInst.getInstallmentNumber(), baseInst.getFromDate(), baseInst.getDueDate(), principal, interest,
                            fundingAnnualRate);
                    result.add(mirror);
                    remainingBalance = remainingBalance.subtract(principal).max(BigDecimal.ZERO);
                }
                return result;
            }
        }

        final BigDecimal pmt = calculateLevelPayment(remainingBalance, periodicRate, count, scale);
        for (int i = 0; i < count; i++) {
            final LoanRediscountInstallment baseInst = existingMirror.get(i);
            final BigDecimal interest = computePeriodicInterest(remainingBalance, periodicRate, scale, roundingMode);
            final BigDecimal principal;
            if (i == count - 1) {
                principal = remainingBalance;
            } else {
                principal = pmt.subtract(interest).max(BigDecimal.ZERO).min(remainingBalance).setScale(scale, roundingMode);
            }
            final LoanRediscountInstallment mirror = LoanRediscountInstallment.createNew(obligation, baseInst.getInstallmentNumber(),
                    baseInst.getFromDate(), baseInst.getDueDate(), principal, interest, fundingAnnualRate);
            result.add(mirror);
            remainingBalance = remainingBalance.subtract(principal).max(BigDecimal.ZERO);
        }
        return result;
    }

    public void recalculateAfterPrepayment(final LoanRediscountObligation obligation, final Loan loan, final BigDecimal extraPrincipalPaid,
            final LoanRediscountPrepaymentStrategy strategy) {
        final int scale = resolveScale(loan);
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();

        final List<LoanRediscountInstallment> pending = obligation.getInstallments().stream().filter(inst -> !inst.isObligationsMet())
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();

        if (pending.isEmpty()) {
            return;
        }

        final BigDecimal newOutstandingPrincipal = nonNull(obligation.getPrincipalOutstanding()).max(BigDecimal.ZERO).setScale(scale,
                roundingMode);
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
            case SYNC_CLIENT_SCHEDULE -> {
                applySyncClientSchedule(pending, loan, newOutstandingPrincipal, scale, roundingMode);
                recalculatePendingInterests(pending, loan, newOutstandingPrincipal);
            }
            case REDUCE_TERM -> applyReduceTermPmt(pending, loan, obligation, newOutstandingPrincipal, scale, roundingMode);
            case REDUCE_INSTALLMENT -> applyReduceInstallmentPmt(pending, loan, obligation, newOutstandingPrincipal, scale, roundingMode);
        }
    }

    public void recalculateForRateChange(final LoanRediscountObligation obligation, final Loan loan, final int fromInstallmentNumber,
            final BigDecimal newFundingAnnualRate) {
        final int scale = resolveScale(loan);
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();

        final List<LoanRediscountInstallment> affected = obligation.getInstallments().stream()
                .filter(inst -> !inst.isObligationsMet() && inst.getInstallmentNumber() >= fromInstallmentNumber)
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();

        if (affected.isEmpty()) {
            return;
        }

        BigDecimal remainingBalance = BigDecimal.ZERO;
        for (final LoanRediscountInstallment inst : affected) {
            inst.setFundingAnnualRate(newFundingAnnualRate);
            remainingBalance = remainingBalance.add(inst.getPrincipalOutstanding());
        }
        remainingBalance = remainingBalance.max(BigDecimal.ZERO).setScale(scale, roundingMode);
        if (remainingBalance.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }

        final BigDecimal periodicRate = calculatePeriodicRate(loan, newFundingAnnualRate);
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);
        if (isFixed30DayPartialPeriodActive(detail)) {
            final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber = mapClientInstallmentsByNumber(loan);
            final boolean[] interestOnly = resolvePendingInterestOnlyFlags(affected, loan, detail, clientByNumber);
            final int amortizingCount = countAmortizingInstallments(interestOnly);
            if (amortizingCount > 0) {
                final BigDecimal newPmt = calculateLevelPayment(remainingBalance, periodicRate, amortizingCount, scale);
                amortizeLevelScheduleFixed30Day(affected, loan, remainingBalance, newPmt, scale, roundingMode, interestOnly,
                        amortizingCount);
                return;
            }
        }
        final BigDecimal newPmt = calculateLevelPayment(remainingBalance, periodicRate, affected.size(), scale);
        amortizeLevelSchedule(affected, remainingBalance, periodicRate, newPmt, scale, roundingMode);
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
        applyAllocatedPrincipals(pending, allocated, loan, scale, roundingMode);
    }

    private void applyReduceTermPmt(final List<LoanRediscountInstallment> pending, final Loan loan,
            final LoanRediscountObligation obligation, final BigDecimal newOutstandingPrincipal, final int scale,
            final RoundingMode roundingMode) {
        final BigDecimal fundingRate = resolveEffectiveRate(pending, obligation);
        final BigDecimal periodicRate = calculatePeriodicRate(loan, fundingRate);
        final BigDecimal firstPeriodInterest = computePeriodicInterest(newOutstandingPrincipal, periodicRate, scale, roundingMode);
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);
        if (isFixed30DayPartialPeriodActive(detail)) {
            final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber = mapClientInstallmentsByNumber(loan);
            final boolean[] interestOnly = resolvePendingInterestOnlyFlags(pending, loan, detail, clientByNumber);
            final int amortizingCount = countAmortizingInstallments(interestOnly);
            if (amortizingCount > 0) {
                LoanRediscountInstallment firstAmortizing = pending.get(0);
                for (int i = 0; i < pending.size(); i++) {
                    if (!interestOnly[i]) {
                        firstAmortizing = pending.get(i);
                        break;
                    }
                }
                BigDecimal currentPmt = firstAmortizing.getTotalDue().setScale(scale, roundingMode);
                if (currentPmt.compareTo(firstPeriodInterest) <= 0) {
                    currentPmt = calculateLevelPayment(newOutstandingPrincipal, periodicRate, amortizingCount, scale);
                }
                amortizeLevelScheduleFixed30Day(pending, loan, newOutstandingPrincipal, currentPmt, scale, roundingMode, interestOnly,
                        amortizingCount);
                return;
            }
        }
        BigDecimal currentPmt = pending.get(0).getTotalDue().setScale(scale, roundingMode);
        if (currentPmt.compareTo(firstPeriodInterest) <= 0) {
            currentPmt = calculateLevelPayment(newOutstandingPrincipal, periodicRate, pending.size(), scale);
        }
        amortizeLevelSchedule(pending, newOutstandingPrincipal, periodicRate, currentPmt, scale, roundingMode);
    }

    private void applyReduceInstallmentPmt(final List<LoanRediscountInstallment> pending, final Loan loan,
            final LoanRediscountObligation obligation, final BigDecimal newOutstandingPrincipal, final int scale,
            final RoundingMode roundingMode) {
        final BigDecimal fundingRate = resolveEffectiveRate(pending, obligation);
        final BigDecimal periodicRate = calculatePeriodicRate(loan, fundingRate);
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);
        if (isFixed30DayPartialPeriodActive(detail)) {
            final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber = mapClientInstallmentsByNumber(loan);
            final boolean[] interestOnly = resolvePendingInterestOnlyFlags(pending, loan, detail, clientByNumber);
            final int amortizingCount = countAmortizingInstallments(interestOnly);
            if (amortizingCount > 0) {
                final BigDecimal newPmt = calculateLevelPayment(newOutstandingPrincipal, periodicRate, amortizingCount, scale);
                amortizeLevelScheduleFixed30Day(pending, loan, newOutstandingPrincipal, newPmt, scale, roundingMode, interestOnly,
                        amortizingCount);
                return;
            }
        }
        final BigDecimal newPmt = calculateLevelPayment(newOutstandingPrincipal, periodicRate, pending.size(), scale);
        amortizeLevelSchedule(pending, newOutstandingPrincipal, periodicRate, newPmt, scale, roundingMode);
    }

    private void amortizeLevelSchedule(final List<LoanRediscountInstallment> installments, final BigDecimal startingPrincipal,
            final BigDecimal periodicRate, final BigDecimal pmt, final int scale, final RoundingMode roundingMode) {
        final LocalDate businessDate = DateUtils.getBusinessLocalDate();
        BigDecimal remainingBalance = startingPrincipal.setScale(scale, roundingMode);
        final int count = installments.size();

        for (int i = 0; i < count; i++) {
            final LoanRediscountInstallment inst = installments.get(i);
            final BigDecimal completedP = nonNull(inst.getPrincipalCompletedDerived());
            final BigDecimal completedI = nonNull(inst.getInterestCompletedDerived());

            if (remainingBalance.compareTo(BigDecimal.ZERO) == 0) {
                inst.setPrincipalAmount(completedP);
                inst.setInterestCharged(completedI);
                inst.setObligationsMet(true);
                if (inst.getObligationsMetOnDate() == null) {
                    inst.setObligationsMetOnDate(businessDate);
                }
                continue;
            }

            final BigDecimal interest = computePeriodicInterest(remainingBalance, periodicRate, scale, roundingMode).max(completedI);
            final BigDecimal principalOut;
            if (i == count - 1) {
                principalOut = remainingBalance;
            } else {
                principalOut = pmt.subtract(interest).max(BigDecimal.ZERO).min(remainingBalance).setScale(scale, roundingMode);
            }

            inst.setPrincipalAmount(completedP.add(principalOut));
            inst.setInterestCharged(interest);
            inst.refreshObligationsMet(null);
            remainingBalance = remainingBalance.subtract(principalOut).max(BigDecimal.ZERO);
        }
    }

    private void amortizeLevelScheduleFixed30Day(final List<LoanRediscountInstallment> installments, final Loan loan,
            final BigDecimal startingPrincipal, final BigDecimal pmt, final int scale, final RoundingMode roundingMode,
            final boolean[] interestOnly, final int amortizingCount) {
        final LocalDate businessDate = DateUtils.getBusinessLocalDate();
        BigDecimal remainingBalance = startingPrincipal.setScale(scale, roundingMode);
        int amortizingRemaining = amortizingCount;

        for (int i = 0; i < installments.size(); i++) {
            final LoanRediscountInstallment inst = installments.get(i);
            final BigDecimal completedP = nonNull(inst.getPrincipalCompletedDerived());
            final BigDecimal completedI = nonNull(inst.getInterestCompletedDerived());

            if (remainingBalance.compareTo(BigDecimal.ZERO) == 0) {
                inst.setPrincipalAmount(completedP);
                inst.setInterestCharged(completedI);
                inst.setObligationsMet(true);
                if (inst.getObligationsMetOnDate() == null) {
                    inst.setObligationsMetOnDate(businessDate);
                }
                continue;
            }

            final BigDecimal interest = calculateInstallmentInterest(loan, remainingBalance, inst.getFundingAnnualRate(),
                    inst.getFromDate(), inst.getDueDate()).max(completedI);

            if (interestOnly[i]) {
                inst.setPrincipalAmount(completedP);
                inst.setInterestCharged(interest);
                inst.refreshObligationsMet(null);
                continue;
            }

            amortizingRemaining--;
            final BigDecimal principalOut;
            if (amortizingRemaining == 0) {
                principalOut = remainingBalance;
            } else {
                principalOut = pmt.subtract(interest).max(BigDecimal.ZERO).min(remainingBalance).setScale(scale, roundingMode);
            }

            inst.setPrincipalAmount(completedP.add(principalOut));
            inst.setInterestCharged(interest);
            inst.refreshObligationsMet(null);
            remainingBalance = remainingBalance.subtract(principalOut).max(BigDecimal.ZERO);
        }
    }

    private BigDecimal computePeriodicInterest(final BigDecimal balance, final BigDecimal periodicRate, final int scale,
            final RoundingMode roundingMode) {
        if (balance == null || balance.compareTo(BigDecimal.ZERO) <= 0 || periodicRate == null
                || periodicRate.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(scale, roundingMode);
        }
        return balance.multiply(periodicRate, MathContext.DECIMAL128).setScale(scale, roundingMode);
    }

    private BigDecimal resolveEffectiveRate(final List<LoanRediscountInstallment> pending, final LoanRediscountObligation obligation) {
        if (!pending.isEmpty() && pending.get(0).getFundingAnnualRate() != null) {
            return pending.get(0).getFundingAnnualRate();
        }
        return obligation.getCurrentFundingRate();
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

    private void applyAllocatedPrincipals(final List<LoanRediscountInstallment> pending, final List<BigDecimal> allocated, final Loan loan,
            final int scale, final RoundingMode roundingMode) {
        final LocalDate businessDate = DateUtils.getBusinessLocalDate();
        final LoanProductRelatedDetail detail = resolveLoanDetail(loan);
        final boolean fixed30Active = isFixed30DayPartialPeriodActive(detail);
        final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber = fixed30Active ? mapClientInstallmentsByNumber(loan)
                : Map.of();
        for (int i = 0; i < pending.size(); i++) {
            final LoanRediscountInstallment inst = pending.get(i);
            final boolean preserveInterestOnly = fixed30Active && nonNull(inst.getInterestCharged()).compareTo(BigDecimal.ZERO) > 0
                    && isPendingInterestOnlyInstallment(inst, loan, detail, clientByNumber);
            final BigDecimal newOut = allocated.get(i).setScale(scale, roundingMode);
            inst.setPrincipalAmount(nonNull(inst.getPrincipalCompletedDerived()).add(newOut));
            if (!preserveInterestOnly && newOut.compareTo(BigDecimal.ZERO) == 0
                    && nonNull(inst.getPrincipalCompletedDerived()).compareTo(BigDecimal.ZERO) == 0
                    && nonNull(inst.getInterestCompletedDerived()).compareTo(BigDecimal.ZERO) == 0) {
                inst.setInterestCharged(BigDecimal.ZERO.setScale(scale, roundingMode));
                inst.setObligationsMet(true);
                if (inst.getObligationsMetOnDate() == null) {
                    inst.setObligationsMetOnDate(businessDate);
                }
            }
        }
    }

    public static LoanRediscountInstallment findTargetInstallmentForRateChange(final List<LoanRediscountInstallment> sortedMirror,
            final Loan loan, final LocalDate effectiveFromDate, final boolean passToClient) {
        if (effectiveFromDate == null) {
            return null;
        }
        if (!passToClient) {
            return findTargetMirrorInstallment(sortedMirror, effectiveFromDate);
        }

        final List<LoanRepaymentScheduleInstallment> clientInstallments = loan.getRepaymentScheduleInstallments().stream()
                .filter(ci -> !ci.isDownPayment() && !ci.isAdditional())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber)).toList();

        Integer firstSafeClientInstallmentNumber = null;
        for (int i = clientInstallments.size() - 1; i >= 0; i--) {
            final LoanRepaymentScheduleInstallment ci = clientInstallments.get(i);
            if (isClientInstallmentCompletelyUnpaid(ci)) {
                firstSafeClientInstallmentNumber = ci.getInstallmentNumber();
            } else {
                break;
            }
        }
        if (firstSafeClientInstallmentNumber == null) {
            return null;
        }

        final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber = new HashMap<>();
        for (final LoanRepaymentScheduleInstallment ci : clientInstallments) {
            clientByNumber.put(ci.getInstallmentNumber(), ci);
        }

        final int minSafeNumber = firstSafeClientInstallmentNumber;
        LoanRediscountInstallment match = sortedMirror.stream()
                .filter(inst -> !inst.isObligationsMet() && inst.getInstallmentNumber() >= minSafeNumber
                        && !inst.getFromDate().isBefore(effectiveFromDate)
                        && isClientInstallmentCompletelyUnpaid(clientByNumber.get(inst.getInstallmentNumber())))
                .findFirst().orElse(null);

        if (match == null) {
            match = sortedMirror.stream()
                    .filter(inst -> !inst.isObligationsMet() && inst.getInstallmentNumber() >= minSafeNumber
                            && inst.getDueDate().isAfter(effectiveFromDate)
                            && isClientInstallmentCompletelyUnpaid(clientByNumber.get(inst.getInstallmentNumber())))
                    .findFirst().orElse(null);
        }
        return match;
    }

    public static LoanRepaymentScheduleInstallment findTargetClientInstallmentForRateChange(final Loan loan,
            final LocalDate effectiveFromDate) {
        if (loan == null || effectiveFromDate == null || loan.getRepaymentScheduleInstallments() == null) {
            return null;
        }
        final List<LoanRepaymentScheduleInstallment> clientInstallments = loan.getRepaymentScheduleInstallments().stream()
                .filter(ci -> !ci.isDownPayment() && !ci.isAdditional())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber)).toList();

        if (clientInstallments.isEmpty()) {
            return null;
        }

        int targetIdx = -1;
        for (int i = 0; i < clientInstallments.size(); i++) {
            final LoanRepaymentScheduleInstallment ci = clientInstallments.get(i);
            if (ci.getFromDate() != null && !ci.getFromDate().isBefore(effectiveFromDate)) {
                targetIdx = i;
                break;
            }
        }
        if (targetIdx < 0) {
            for (int i = 0; i < clientInstallments.size(); i++) {
                final LoanRepaymentScheduleInstallment ci = clientInstallments.get(i);
                if (ci.getDueDate() != null && ci.getDueDate().isAfter(effectiveFromDate)) {
                    targetIdx = i;
                    break;
                }
            }
        }
        if (targetIdx < 0) {
            return null;
        }

        for (int i = targetIdx; i < clientInstallments.size(); i++) {
            if (!isClientInstallmentCompletelyUnpaid(clientInstallments.get(i))) {
                return null;
            }
        }
        return clientInstallments.get(targetIdx);
    }

    public static boolean isClientInstallmentCompletelyUnpaid(final LoanRepaymentScheduleInstallment ci) {
        if (ci == null || ci.isObligationsMet()) {
            return false;
        }
        return nonNull(ci.getPrincipalCompleted()).compareTo(BigDecimal.ZERO) == 0
                && nonNull(ci.getInterestPaid()).compareTo(BigDecimal.ZERO) == 0
                && nonNull(ci.getFeeChargesPaid()).compareTo(BigDecimal.ZERO) == 0
                && nonNull(ci.getPenaltyChargesPaid()).compareTo(BigDecimal.ZERO) == 0
                && nonNull(ci.getInterestWaived()).compareTo(BigDecimal.ZERO) == 0;
    }

    private static LoanRediscountInstallment findTargetMirrorInstallment(final List<LoanRediscountInstallment> sorted,
            final LocalDate effectiveFromDate) {
        LoanRediscountInstallment match = sorted.stream()
                .filter(inst -> !inst.isObligationsMet() && !inst.getFromDate().isBefore(effectiveFromDate)).findFirst().orElse(null);
        if (match == null) {
            match = sorted.stream().filter(inst -> !inst.isObligationsMet() && inst.getDueDate().isAfter(effectiveFromDate)).findFirst()
                    .orElse(null);
        }
        return match;
    }

    BigDecimal calculateFixed30DayPeriodFraction(final LocalDate fromDate, final LocalDate dueDate, final LocalDate seedDate) {
        if (fromDate == null || dueDate == null || !DateUtils.isBefore(fromDate, dueDate)) {
            return BigDecimal.ZERO;
        }
        final LocalDate effectiveSeedDate = seedDate != null ? seedDate : fromDate;
        final LocalDate expectedFullMonthEndDate = (LocalDate) CalendarUtils.adjustDate(fromDate.plusMonths(1), effectiveSeedDate,
                PeriodFrequencyType.MONTHS);
        if (DateUtils.isEqual(dueDate, expectedFullMonthEndDate)) {
            return BigDecimal.ONE;
        }
        final int commercialDays = calculateCommercial30DayCount(fromDate, dueDate);
        return BigDecimal.valueOf(commercialDays).divide(FIXED_30_DAYS, MoneyHelper.getMathContext());
    }

    private static int calculateCommercial30DayCount(final LocalDate startDate, final LocalDate endDate) {
        final int d1 = (startDate.getDayOfMonth() == 31
                || (startDate.getMonthValue() == 2 && startDate.getDayOfMonth() == startDate.lengthOfMonth())) ? 30
                        : startDate.getDayOfMonth();
        final int d2 = (endDate.getDayOfMonth() == 31
                || (endDate.getMonthValue() == 2 && endDate.getDayOfMonth() == endDate.lengthOfMonth())) ? 30 : endDate.getDayOfMonth();
        final int days30 = 360 * (endDate.getYear() - startDate.getYear()) + 30 * (endDate.getMonthValue() - startDate.getMonthValue())
                + (d2 - d1);
        return Math.max(0, days30);
    }

    private boolean isFixed30DayPartialPeriodActive(final LoanProductRelatedDetail detail) {
        if (detail == null || !detail.isUseFixed30DayPartialPeriod()) {
            return false;
        }
        final PeriodFrequencyType frequency = detail.getRepaymentPeriodFrequencyType() != null ? detail.getRepaymentPeriodFrequencyType()
                : PeriodFrequencyType.MONTHS;
        return frequency == PeriodFrequencyType.MONTHS;
    }

    private LocalDate resolveSeedDate(final Loan loan, final LocalDate fallbackDate) {
        if (loan != null && loan.getExpectedFirstRepaymentOnDate() != null) {
            return loan.getExpectedFirstRepaymentOnDate();
        }
        return fallbackDate;
    }

    private Map<Integer, LoanRepaymentScheduleInstallment> mapClientInstallmentsByNumber(final Loan loan) {
        final Map<Integer, LoanRepaymentScheduleInstallment> map = new HashMap<>();
        if (loan == null || loan.getRepaymentScheduleInstallments() == null) {
            return map;
        }
        for (final LoanRepaymentScheduleInstallment ci : loan.getRepaymentScheduleInstallments()) {
            if (!ci.isDownPayment() && !ci.isAdditional()) {
                map.put(ci.getInstallmentNumber(), ci);
            }
        }
        return map;
    }

    private boolean[] resolvePendingInterestOnlyFlags(final List<LoanRediscountInstallment> installments, final Loan loan,
            final LoanProductRelatedDetail detail, final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber) {
        final boolean[] flags = new boolean[installments.size()];
        for (int i = 0; i < installments.size(); i++) {
            flags[i] = isPendingInterestOnlyInstallment(installments.get(i), loan, detail, clientByNumber);
        }
        return flags;
    }

    private int countAmortizingInstallments(final boolean[] interestOnly) {
        int count = 0;
        for (final boolean flag : interestOnly) {
            if (!flag) {
                count++;
            }
        }
        return count;
    }

    private boolean isPendingInterestOnlyInstallment(final LoanRediscountInstallment inst, final Loan loan,
            final LoanProductRelatedDetail detail, final Map<Integer, LoanRepaymentScheduleInstallment> clientByNumber) {
        if (inst == null || inst.isObligationsMet()) {
            return false;
        }
        if (nonNull(inst.getPrincipalAmount()).compareTo(BigDecimal.ZERO) > 0
                || nonNull(inst.getPrincipalCompletedDerived()).compareTo(BigDecimal.ZERO) > 0) {
            return false;
        }
        final LoanRepaymentScheduleInstallment clientInst = clientByNumber.get(inst.getInstallmentNumber());
        if (clientInst != null && nonNull(clientInst.getPrincipal()).compareTo(BigDecimal.ZERO) == 0) {
            return true;
        }
        final int repayEvery = detail != null && detail.getRepayEvery() != null && detail.getRepayEvery() > 0 ? detail.getRepayEvery() : 1;
        final BigDecimal periodFraction = calculateFixed30DayPeriodFraction(inst.getFromDate(), inst.getDueDate(),
                resolveSeedDate(loan, inst.getFromDate()));
        return periodFraction.compareTo(BigDecimal.valueOf(repayEvery)) < 0;
    }

    private LoanProductRelatedDetail resolveLoanDetail(final Loan loan) {
        if (loan == null) {
            return null;
        }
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
