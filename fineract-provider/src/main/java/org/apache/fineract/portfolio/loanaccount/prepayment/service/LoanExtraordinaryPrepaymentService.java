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
package org.apache.fineract.portfolio.loanaccount.prepayment.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanInstallmentCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransaction;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepayment;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepaymentRepository;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepaymentStrategy;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountScheduleCalculator;
import org.apache.fineract.portfolio.loanaccount.service.LoanBalanceService;
import org.apache.fineract.portfolio.loanaccount.service.LoanChargeService;
import org.apache.fineract.portfolio.loanaccount.service.ReprocessLoanTransactionsService;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
public class LoanExtraordinaryPrepaymentService {

    public static final String EXCESS_PAYMENT_MODE_PARAM = "excessPaymentMode";
    public static final String PREPAYMENT_STRATEGY_PARAM = "prepaymentStrategy";
    public static final String EXCESS_MODE_ADVANCE_INSTALLMENTS = "ADVANCE_INSTALLMENTS";
    public static final String EXCESS_MODE_EXTRAORDINARY_PRINCIPAL = "EXTRAORDINARY_PRINCIPAL";

    private static final Gson GSON = new GsonBuilder().create();

    private final LoanExtraordinaryPrepaymentRepository prepaymentRepository;
    private final LoanRediscountScheduleCalculator scheduleCalculator;
    private final LoanRediscountRateHistoryRepository rediscountRateHistoryRepository;
    private final LoanRediscountObligationRepository rediscountObligationRepository;
    private final ReprocessLoanTransactionsService reprocessLoanTransactionsService;
    private final LoanBalanceService loanBalanceService;
    private final LoanChargeService loanChargeService;

    public LoanExtraordinaryPrepaymentService(final LoanExtraordinaryPrepaymentRepository prepaymentRepository,
            final LoanRediscountScheduleCalculator scheduleCalculator,
            final LoanRediscountRateHistoryRepository rediscountRateHistoryRepository,
            final LoanRediscountObligationRepository rediscountObligationRepository,
            @Lazy final ReprocessLoanTransactionsService reprocessLoanTransactionsService, final LoanBalanceService loanBalanceService,
            final LoanChargeService loanChargeService) {
        this.prepaymentRepository = prepaymentRepository;
        this.scheduleCalculator = scheduleCalculator;
        this.rediscountRateHistoryRepository = rediscountRateHistoryRepository;
        this.rediscountObligationRepository = rediscountObligationRepository;
        this.reprocessLoanTransactionsService = reprocessLoanTransactionsService;
        this.loanBalanceService = loanBalanceService;
        this.loanChargeService = loanChargeService;
    }

    public record SnapshotContext(LocalDate transactionDate, LoanExtraordinaryPrepaymentStrategy strategy, Integer targetInstallmentNumber,
            BigDecimal extraPrincipalAmount, LocalDate previousExpectedMaturityDate, String previousScheduleSnapshot) {
    }

    public record TemplateEligibility(boolean isInterestRecalculationEnabled, String loanScheduleType, boolean isRediscounted,
            boolean eligibleForExtraordinaryPrincipalPrepayment, String extraordinaryPrepaymentIneligibleReason,
            BigDecimal nextInstallmentDueAmount, BigDecimal outstandingPrincipalBalance) {
    }

    private record PlannedInstallment(LoanRepaymentScheduleInstallment installment, BigDecimal principal, BigDecimal interest) {
    }

    private static final class ScheduleSnapshotPayload {

        List<InstallmentSnapshot> installments;
        List<Long> rateVariationIds;
        List<Long> rateHistoryIds;
    }

    private static final class InstallmentSnapshot {

        Integer installmentNumber;
        String fromDate;
        String dueDate;
        BigDecimal principal;
        BigDecimal interestCharged;
        BigDecimal feeChargesCharged;
        BigDecimal penaltyCharges;
        boolean recalculatedInterestComponent;
    }

    public boolean isExtraordinaryPrincipalPrepayment(final Long loanTransactionId) {
        if (loanTransactionId == null) {
            return false;
        }
        return prepaymentRepository.existsByLoanTransactionId(loanTransactionId);
    }

    public TemplateEligibility evaluateTemplateEligibility(final Loan loan) {
        final boolean isInterestRecalc = loan.isInterestRecalculationEnabled();
        final String scheduleType = loan.getLoanRepaymentScheduleDetail() != null
                && loan.getLoanRepaymentScheduleDetail().getLoanScheduleType() != null
                        ? loan.getLoanRepaymentScheduleDetail().getLoanScheduleType().name()
                        : null;
        final boolean isRediscounted = isLoanRediscounted(loan.getId());

        final MonetaryCurrency currency = loan.getCurrency();
        final List<LoanRepaymentScheduleInstallment> regularInstallments = getRegularInstallments(loan);
        final int targetIndex = findFirstUnpaidIndex(regularInstallments);
        final LoanRepaymentScheduleInstallment targetInstallment = targetIndex >= 0 ? regularInstallments.get(targetIndex) : null;
        final BigDecimal nextInstallmentDueAmount = targetInstallment != null ? calculateInstallmentDue(targetInstallment, currency)
                : BigDecimal.ZERO;
        final BigDecimal outstandingPrincipalBalance = loan.getSummary() != null && loan.getSummary().getTotalPrincipalOutstanding() != null
                ? loan.getSummary().getTotalPrincipalOutstanding()
                : regularInstallments.stream().map(i -> i.getPrincipalOutstanding(currency).getAmount()).reduce(BigDecimal.ZERO,
                        BigDecimal::add);

        String ineligibleReason = null;
        if (isInterestRecalc) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.not.allowed.with.interest.recalculation";
        } else if (loan.isProgressiveSchedule()) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.not.allowed.for.progressive.schedule";
        } else if (isFlatInterest(loan)) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.not.allowed.for.flat.interest";
        } else if (!loan.isOpen()) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.loan.not.active";
        } else if (hasOutstandingOverduePenaltyCharge(loan, currency)) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.loan.has.overdue.penalties";
        } else if (hasPercentageOfPrincipalInstallmentFee(loan)) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.percentage.installment.fee.not.supported";
        } else if (hasWaivedInstallmentCharge(loan, currency)) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.waived.installment.charge.not.supported";
        } else if (targetInstallment == null || targetIndex >= regularInstallments.size() - 1) {
            ineligibleReason = "error.msg.loan.extraordinary.prepayment.no.future.installments";
        }

        return new TemplateEligibility(isInterestRecalc, scheduleType, isRediscounted, ineligibleReason == null, ineligibleReason,
                nextInstallmentDueAmount, outstandingPrincipalBalance);
    }

    public SnapshotContext validateAndApplyBeforeRepayment(final Loan loan, final LocalDate transactionDate,
            final BigDecimal transactionAmount, final LoanExtraordinaryPrepaymentStrategy strategy) {
        if (strategy == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.strategy.required",
                    "Prepayment strategy (REDUCE_TERM or REDUCE_INSTALLMENT) is required for EXTRAORDINARY_PRINCIPAL mode.");
        }
        if (loan.isInterestRecalculationEnabled()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.not.allowed.with.interest.recalculation",
                    "Extraordinary principal prepayment mode is not allowed when native interest recalculation is enabled.");
        }
        if (loan.isProgressiveSchedule()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.not.allowed.for.progressive.schedule",
                    "Extraordinary principal prepayment mode is only supported for CUMULATIVE schedules.");
        }
        if (isFlatInterest(loan)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.not.allowed.for.flat.interest",
                    "Extraordinary principal prepayment mode is only supported for declining balance loans.");
        }
        if (!loan.isOpen()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.loan.not.active",
                    "Extraordinary principal prepayment requires an active loan.");
        }

        final MonetaryCurrency currency = loan.getCurrency();
        final int scale = currency.getDigitsAfterDecimal();
        final RoundingMode roundingMode = MoneyHelper.getRoundingMode();

        final List<LoanRepaymentScheduleInstallment> regularInstallments = getRegularInstallments(loan);
        if (hasOverdueUnpaidInstallment(regularInstallments, transactionDate)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.loan.has.overdue.installments",
                    "Loan must be current (no overdue unpaid installments) to apply an extraordinary principal prepayment.");
        }
        if (hasOutstandingOverduePenaltyCharge(loan, currency)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.loan.has.overdue.penalties",
                    "Loan has unpaid overdue penalty charges; pay overdue penalties before applying an extraordinary principal prepayment.");
        }

        validateChronologicalOrder(loan, transactionDate);
        validateNotBlockedByActiveExtraordinaryPrepayment(loan, transactionDate);

        if (hasPercentageOfPrincipalInstallmentFee(loan)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.percentage.installment.fee.not.supported",
                    "Extraordinary principal prepayment is not supported on loans with percentage-of-principal installment fees.");
        }
        if (hasWaivedInstallmentCharge(loan, currency)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.waived.installment.charge.not.supported",
                    "Extraordinary principal prepayment is not supported when an installment charge has a prior waiver.");
        }

        final int targetIndex = findFirstUnpaidIndex(regularInstallments);
        if (targetIndex < 0 || targetIndex >= regularInstallments.size() - 1) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.no.future.installments",
                    "There are no future installments remaining to recalculate after the current installment.");
        }

        final LoanRepaymentScheduleInstallment targetInstallment = regularInstallments.get(targetIndex);
        final List<LoanRepaymentScheduleInstallment> futureInstallments = new ArrayList<>(
                regularInstallments.subList(targetIndex + 1, regularInstallments.size()));

        final BigDecimal targetDue = calculateInstallmentDue(targetInstallment, currency).setScale(scale, roundingMode);
        if (transactionAmount == null || transactionAmount.compareTo(targetDue) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.amount.must.exceed.installment.due",
                    "Transaction amount must strictly exceed the current installment due amount to apply an extraordinary principal prepayment.",
                    targetDue);
        }

        final BigDecimal extraPrincipal = transactionAmount.subtract(targetDue).setScale(scale, roundingMode);
        BigDecimal futurePrincipalRemaining = BigDecimal.ZERO;
        for (final LoanRepaymentScheduleInstallment futureInst : futureInstallments) {
            if (futureInst.isObligationsMet() || futureInst.getTotalPaid(currency).isGreaterThanZero()) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.future.installment.has.payments",
                        "Cannot apply extraordinary principal prepayment when a future installment already has payments.");
            }
            futurePrincipalRemaining = futurePrincipalRemaining.add(nonNull(futureInst.getPrincipal()));
        }
        futurePrincipalRemaining = futurePrincipalRemaining.setScale(scale, roundingMode);

        if (extraPrincipal.compareTo(futurePrincipalRemaining) >= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.full.payoff.use.prepay.loan",
                    "Payment amount settles the entire remaining principal balance; use Prepay Loan instead.");
        }

        final BigDecimal newFuturePrincipal = futurePrincipalRemaining.subtract(extraPrincipal).setScale(scale, roundingMode);

        final List<PlannedInstallment> plannedFuture = new ArrayList<>();
        final List<LoanRepaymentScheduleInstallment> toRemove = new ArrayList<>();

        if (strategy == LoanExtraordinaryPrepaymentStrategy.REDUCE_INSTALLMENT) {
            planReduceInstallment(loan, futureInstallments, newFuturePrincipal, scale, roundingMode, plannedFuture);
        } else {
            planReduceTerm(loan, futureInstallments, futurePrincipalRemaining, newFuturePrincipal, scale, roundingMode, plannedFuture,
                    toRemove);
        }

        if (plannedFuture.isEmpty()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.full.payoff.use.prepay.loan",
                    "Payment amount settles all remaining installments; use Prepay Loan instead.");
        }

        final LocalDate newMaturityDate = plannedFuture.get(plannedFuture.size() - 1).installment().getDueDate();

        validateRemovableInstallments(loan, toRemove, transactionDate, currency);
        validateNoActiveChargesAfterNewMaturity(loan, newMaturityDate);

        // Capture invariants & snapshot BEFORE mutating any entity
        final BigDecimal expectedTotalPrincipal = regularInstallments.stream().map(i -> nonNull(i.getPrincipal()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(scale, roundingMode);
        final Map<Integer, BigDecimal> priorPrincipals = new HashMap<>();
        final Map<Integer, BigDecimal> priorInterests = new HashMap<>();
        for (int i = 0; i < targetIndex; i++) {
            final LoanRepaymentScheduleInstallment past = regularInstallments.get(i);
            priorPrincipals.put(past.getInstallmentNumber(), nonNull(past.getPrincipal()));
            priorInterests.put(past.getInstallmentNumber(), nonNull(past.getInterestCharged()));
        }
        final LocalDate previousExpectedMaturityDate = loan.getExpectedMaturityDate();
        final String snapshotJson = serializeSnapshot(loan, regularInstallments);

        // Apply schedule mutations
        final BigDecimal newTargetPrincipal = nonNull(targetInstallment.getPrincipal()).add(extraPrincipal).setScale(scale, roundingMode);
        targetInstallment.updatePrincipal(newTargetPrincipal);

        for (final PlannedInstallment planned : plannedFuture) {
            planned.installment().updatePrincipal(planned.principal());
            planned.installment().updateInterestCharged(planned.interest());
        }

        if (!toRemove.isEmpty()) {
            detachInstallmentChargesForRemovedInstallments(loan, toRemove);
            loan.getRepaymentScheduleInstallments().removeAll(toRemove);
        }

        // Synchronize EXCLUSIVELY active INSTALLMENT_FEE charges (never touch OVERDUE_INSTALLMENT)
        syncInstallmentFeeChargesOnly(loan);

        // Verify strict mathematical invariants before proceeding
        validateScheduleInvariants(loan, expectedTotalPrincipal, priorPrincipals, priorInterests, scale, roundingMode);

        loan.updateLoanScheduleDependentDerivedFields();
        reprocessLoanTransactionsService.reprocessTransactions(loan);
        loanBalanceService.updateLoanSummaryDerivedFields(loan);

        return new SnapshotContext(transactionDate, strategy, targetInstallment.getInstallmentNumber(), extraPrincipal,
                previousExpectedMaturityDate, snapshotJson);
    }

    public LoanExtraordinaryPrepayment recordAppliedPrepayment(final Loan loan, final LoanTransaction loanTransaction,
            final SnapshotContext context) {
        final LoanExtraordinaryPrepayment record = LoanExtraordinaryPrepayment.create(loan.getId(), loanTransaction.getId(),
                context.transactionDate(), context.strategy(), context.targetInstallmentNumber(), context.extraPrincipalAmount(),
                context.previousExpectedMaturityDate(), context.previousScheduleSnapshot());
        return prepaymentRepository.save(record);
    }

    public void validateNotBlockedByActiveExtraordinaryPrepayment(final Loan loan, final LocalDate activityDate) {
        if (loan == null || loan.getId() == null || activityDate == null) {
            return;
        }
        if (prepaymentRepository.existsActiveAfterDate(loan.getId(), activityDate)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.backdated.activity.blocked",
                    "Cannot register or modify an activity dated before an active extraordinary principal prepayment.");
        }
    }

    /**
     * Guards adjustment/undo of any loan transaction when extraordinary principal prepayments exist.
     *
     * @return {@code true} if {@code transactionToAdjust} is an extraordinary principal prepayment and its snapshot was
     *         restored on {@code loan}; {@code false} for ordinary transactions.
     */
    public boolean handleUndoIfExtraordinaryPrepayment(final Loan loan, final LoanTransaction transactionToAdjust,
            final BigDecimal newAmount) {
        if (loan == null || transactionToAdjust == null || transactionToAdjust.getId() == null) {
            return false;
        }

        final Optional<LoanExtraordinaryPrepayment> prepaymentOpt = prepaymentRepository
                .findByLoanTransactionId(transactionToAdjust.getId());
        if (prepaymentOpt.isEmpty()) {
            // Ordinary transaction: block Undo/Edit if there is any active extraordinary prepayment after it
            final List<LoanExtraordinaryPrepayment> activePrepayments = prepaymentRepository
                    .findByLoanIdAndReversedFalseOrderByTransactionDateDescIdDesc(loan.getId());
            for (final LoanExtraordinaryPrepayment active : activePrepayments) {
                if (isAfterInChronologicalOrder(active.getTransactionDate(), active.getLoanTransactionId(),
                        transactionToAdjust.getTransactionDate(), transactionToAdjust.getId())) {
                    throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.cannot.adjust.prior.transaction",
                            "Cannot undo or edit a transaction while a subsequent extraordinary principal prepayment is active.");
                }
            }
            return false;
        }

        final LoanExtraordinaryPrepayment prepayment = prepaymentOpt.get();
        if (prepayment.isReversed()) {
            return false;
        }

        // Block Edit (newAmount > 0)
        if (newAmount != null && newAmount.compareTo(BigDecimal.ZERO) > 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.edit.not.allowed",
                    "An extraordinary principal prepayment cannot be edited directly; undo it first and post a new repayment.");
        }

        // Strict LIFO: no subsequent active user transactions
        for (final LoanTransaction tx : loan.getLoanTransactions()) {
            if (tx.isReversed() || tx.isAccrual() || tx.isAccrualAdjustment()) {
                continue;
            }
            if (Objects.equals(tx.getId(), transactionToAdjust.getId())) {
                continue;
            }
            if (isAfterInChronologicalOrder(tx.getTransactionDate(), tx.getId(), transactionToAdjust.getTransactionDate(),
                    transactionToAdjust.getId())) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.undo.requires.lifo",
                        "Extraordinary principal prepayment can only be undone in strict LIFO order (undo subsequent transactions first).");
            }
        }

        final ScheduleSnapshotPayload payload = deserializeSnapshot(prepayment.getPreviousScheduleSnapshot());

        // Strict LIFO: no subsequent rate changes in m_loan_term_variations or m_loan_rediscount_rate_history
        validateNoSubsequentRateChanges(loan, prepayment, payload);

        // Restore exact schedule from snapshot
        restoreScheduleFromSnapshot(loan, payload.installments);

        // Resynchronize EXCLUSIVELY active INSTALLMENT_FEE charges (never touch OVERDUE_INSTALLMENT)
        syncInstallmentFeeChargesOnly(loan);

        loan.updateLoanScheduleDependentDerivedFields();
        prepayment.markReversed(DateUtils.getBusinessLocalDate());
        prepaymentRepository.save(prepayment);

        return true;
    }

    private void planReduceInstallment(final Loan loan, final List<LoanRepaymentScheduleInstallment> futureInstallments,
            final BigDecimal newFuturePrincipal, final int scale, final RoundingMode roundingMode,
            final List<PlannedInstallment> plannedFuture) {
        final int remainingCount = futureInstallments.size();
        final BigDecimal firstFutureRate = resolveEffectiveAnnualRate(loan, futureInstallments.get(0).getDueDate());
        final BigDecimal periodicRate = scheduleCalculator.calculatePeriodicRate(loan, firstFutureRate);
        final BigDecimal newPmt = scheduleCalculator.calculateLevelPayment(newFuturePrincipal, periodicRate, remainingCount, scale);

        BigDecimal remainingBalance = newFuturePrincipal;
        for (int i = 0; i < remainingCount; i++) {
            final LoanRepaymentScheduleInstallment inst = futureInstallments.get(i);
            final BigDecimal annualRate = resolveEffectiveAnnualRate(loan, inst.getDueDate());
            final BigDecimal interest = scheduleCalculator.calculateInstallmentInterest(loan, remainingBalance, annualRate,
                    inst.getFromDate(), inst.getDueDate());
            final BigDecimal principal;
            if (i == remainingCount - 1) {
                principal = remainingBalance.setScale(scale, roundingMode);
            } else {
                final BigDecimal candidate = newPmt.subtract(interest).setScale(scale, roundingMode);
                if (candidate.compareTo(BigDecimal.ZERO) <= 0) {
                    principal = remainingBalance.divide(BigDecimal.valueOf(remainingCount - i), scale, roundingMode).min(remainingBalance);
                } else {
                    principal = candidate.min(remainingBalance);
                }
            }
            plannedFuture.add(new PlannedInstallment(inst, principal, interest));
            remainingBalance = remainingBalance.subtract(principal).max(BigDecimal.ZERO).setScale(scale, roundingMode);
        }
    }

    private void planReduceTerm(final Loan loan, final List<LoanRepaymentScheduleInstallment> futureInstallments,
            final BigDecimal futurePrincipalRemaining, final BigDecimal newFuturePrincipal, final int scale,
            final RoundingMode roundingMode, final List<PlannedInstallment> plannedFuture,
            final List<LoanRepaymentScheduleInstallment> toRemove) {
        final LoanRepaymentScheduleInstallment firstFuture = futureInstallments.get(0);
        final BigDecimal firstFutureRate = resolveEffectiveAnnualRate(loan, firstFuture.getDueDate());
        final BigDecimal periodicRate = scheduleCalculator.calculatePeriodicRate(loan, firstFutureRate);

        BigDecimal currentPmt = nonNull(firstFuture.getPrincipal()).add(nonNull(firstFuture.getInterestCharged())).setScale(scale,
                roundingMode);
        if (currentPmt.compareTo(BigDecimal.ZERO) <= 0) {
            currentPmt = scheduleCalculator.calculateLevelPayment(futurePrincipalRemaining, periodicRate, futureInstallments.size(), scale);
        }

        BigDecimal remainingBalance = newFuturePrincipal;
        final int count = futureInstallments.size();
        for (int i = 0; i < count; i++) {
            final LoanRepaymentScheduleInstallment inst = futureInstallments.get(i);
            if (remainingBalance.compareTo(BigDecimal.ZERO) <= 0) {
                toRemove.add(inst);
                continue;
            }
            final BigDecimal annualRate = resolveEffectiveAnnualRate(loan, inst.getDueDate());
            final BigDecimal interest = scheduleCalculator.calculateInstallmentInterest(loan, remainingBalance, annualRate,
                    inst.getFromDate(), inst.getDueDate());
            final BigDecimal principal;
            if (i == count - 1) {
                principal = remainingBalance.setScale(scale, roundingMode);
            } else {
                final BigDecimal candidate = currentPmt.subtract(interest).setScale(scale, roundingMode);
                if (candidate.compareTo(BigDecimal.ZERO) <= 0) {
                    principal = remainingBalance.divide(BigDecimal.valueOf(count - i), scale, roundingMode).min(remainingBalance);
                } else {
                    principal = candidate.min(remainingBalance);
                }
            }
            plannedFuture.add(new PlannedInstallment(inst, principal, interest));
            remainingBalance = remainingBalance.subtract(principal).max(BigDecimal.ZERO).setScale(scale, roundingMode);
        }
    }

    private void validateRemovableInstallments(final Loan loan, final List<LoanRepaymentScheduleInstallment> toRemove,
            final LocalDate transactionDate, final MonetaryCurrency currency) {
        if (toRemove.isEmpty()) {
            return;
        }
        final Set<LoanRepaymentScheduleInstallment> overdueReferencedInstallments = new HashSet<>();
        if (loan.getCharges() != null) {
            for (final LoanCharge charge : loan.getCharges()) {
                if (charge.getOverdueInstallmentCharge() != null && charge.getOverdueInstallmentCharge().getInstallment() != null) {
                    overdueReferencedInstallments.add(charge.getOverdueInstallmentCharge().getInstallment());
                }
            }
        }

        for (final LoanRepaymentScheduleInstallment rem : toRemove) {
            if (rem.getDueDate() == null || !rem.getDueDate().isAfter(transactionDate)) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.cannot.remove.non.future.installment",
                        "Cannot remove an installment whose due date is not strictly in the future.");
            }
            if (rem.isObligationsMet() || rem.getTotalPaid(currency).isGreaterThanZero()) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.cannot.remove.paid.installment",
                        "Cannot remove an installment that already has payments.");
            }
            if (rem.getLoanTransactionToRepaymentScheduleMappings() != null
                    && !rem.getLoanTransactionToRepaymentScheduleMappings().isEmpty()) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.cannot.remove.mapped.installment",
                        "Cannot remove an installment that has transaction mappings.");
            }
            if (overdueReferencedInstallments.contains(rem)) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.cannot.remove.overdue.installment",
                        "Cannot remove an installment referenced by an overdue penalty charge.");
            }
        }
    }

    private void validateNoActiveChargesAfterNewMaturity(final Loan loan, final LocalDate newMaturityDate) {
        if (loan.getCharges() == null || newMaturityDate == null) {
            return;
        }
        for (final LoanCharge charge : loan.getCharges()) {
            if (!charge.isActive()) {
                continue;
            }
            if ((charge.isSpecifiedDueDate() || charge.isOverdueInstallmentCharge()) && charge.getDueLocalDate() != null
                    && charge.getDueLocalDate().isAfter(newMaturityDate)) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.charge.due.after.new.maturity",
                        "Cannot reduce term because an active charge has a due date after the new maturity date.",
                        charge.getDueLocalDate());
            }
        }
    }

    private void detachInstallmentChargesForRemovedInstallments(final Loan loan, final List<LoanRepaymentScheduleInstallment> toRemove) {
        if (loan.getCharges() == null || toRemove.isEmpty()) {
            return;
        }
        final Set<LoanRepaymentScheduleInstallment> removeSet = new HashSet<>(toRemove);
        for (final LoanCharge charge : loan.getCharges()) {
            if (!charge.isActive() || !charge.isInstalmentFee()) {
                continue;
            }
            final List<LoanInstallmentCharge> matching = charge.getLoanInstallmentCharge().stream()
                    .filter(lic -> lic.getInstallment() != null && removeSet.contains(lic.getInstallment())).toList();
            for (final LoanInstallmentCharge lic : matching) {
                charge.getLoanInstallmentCharge().remove(lic);
                if (lic.getInstallment() != null && lic.getInstallment().getInstallmentCharges() != null) {
                    lic.getInstallment().getInstallmentCharges().remove(lic);
                }
            }
        }
    }

    private void syncInstallmentFeeChargesOnly(final Loan loan) {
        if (loan.getCharges() == null) {
            return;
        }
        final List<LoanRepaymentScheduleInstallment> regularInstallments = getRegularInstallments(loan);
        final Set<LoanRepaymentScheduleInstallment> regularSet = new HashSet<>(regularInstallments);

        for (final LoanCharge charge : loan.getCharges()) {
            if (!charge.isActive() || !charge.isInstalmentFee()) {
                continue;
            }
            if (charge.getChargeCalculation().isFlat()) {
                final List<LoanInstallmentCharge> stale = charge.getLoanInstallmentCharge().stream()
                        .filter(lic -> lic.getInstallment() == null || !regularSet.contains(lic.getInstallment())).toList();
                for (final LoanInstallmentCharge lic : stale) {
                    charge.getLoanInstallmentCharge().remove(lic);
                    if (lic.getInstallment() != null && lic.getInstallment().getInstallmentCharges() != null) {
                        lic.getInstallment().getInstallmentCharges().remove(lic);
                    }
                }

                final Set<Integer> coveredNumbers = new HashSet<>();
                for (final LoanInstallmentCharge lic : charge.getLoanInstallmentCharge()) {
                    if (lic.getInstallment() != null && lic.getInstallment().getInstallmentNumber() != null) {
                        coveredNumbers.add(lic.getInstallment().getInstallmentNumber());
                    }
                }

                for (final LoanRepaymentScheduleInstallment inst : regularInstallments) {
                    if (!coveredNumbers.contains(inst.getInstallmentNumber())) {
                        final LoanInstallmentCharge newLic = new LoanInstallmentCharge(charge.amountOrPercentage(), charge, inst);
                        charge.getLoanInstallmentCharge().add(newLic);
                        inst.getInstallmentCharges().add(newLic);
                    }
                }

                Money totalAmount = Money.zero(loan.getCurrency());
                for (final LoanInstallmentCharge lic : charge.getLoanInstallmentCharge()) {
                    totalAmount = totalAmount.plus(lic.getAmount());
                }
                charge.setAmount(totalAmount.getAmount());
            } else {
                // Only PERCENT_OF_INTEREST reaches here (PERCENT_OF_AMOUNT / PERCENT_OF_AMOUNT_AND_INTEREST are
                // blocked)
                loanChargeService.updateInstallmentCharges(charge);
            }
        }
    }

    private void validateScheduleInvariants(final Loan loan, final BigDecimal expectedTotalPrincipal,
            final Map<Integer, BigDecimal> priorPrincipals, final Map<Integer, BigDecimal> priorInterests, final int scale,
            final RoundingMode roundingMode) {
        final List<LoanRepaymentScheduleInstallment> updatedRegular = getRegularInstallments(loan);
        final BigDecimal actualTotalPrincipal = updatedRegular.stream().map(i -> nonNull(i.getPrincipal()))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(scale, roundingMode);
        if (actualTotalPrincipal.compareTo(expectedTotalPrincipal) != 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.principal.invariant.violated",
                    "Schedule principal invariant violated: expected " + expectedTotalPrincipal + " but found " + actualTotalPrincipal);
        }

        for (final LoanRepaymentScheduleInstallment inst : updatedRegular) {
            final Integer num = inst.getInstallmentNumber();
            if (priorPrincipals.containsKey(num)) {
                if (nonNull(inst.getPrincipal()).compareTo(priorPrincipals.get(num)) != 0
                        || nonNull(inst.getInterestCharged()).compareTo(priorInterests.get(num)) != 0) {
                    throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.prior.installment.mutated",
                            "Prior installment " + num + " must not be modified during extraordinary principal prepayment.");
                }
            }
        }
    }

    private void validateNoSubsequentRateChanges(final Loan loan, final LoanExtraordinaryPrepayment prepayment,
            final ScheduleSnapshotPayload payload) {
        final Set<Long> snapshotVariationIds = payload.rateVariationIds != null ? new HashSet<>(payload.rateVariationIds) : Set.of();
        for (final LoanTermVariations variation : loan.getActiveLoanTermVariations()) {
            if (variation.getTermType().isInterestRateFromInstallment()) {
                if (variation.getId() != null && !snapshotVariationIds.contains(variation.getId())) {
                    throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.undo.blocked.by.rate.change",
                            "Cannot undo extraordinary principal prepayment because an interest rate change was applied afterward.");
                }
                if (variation.getId() == null && variation.fetchTermApplicaDate() != null
                        && variation.fetchTermApplicaDate().isAfter(prepayment.getTransactionDate())) {
                    throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.undo.blocked.by.rate.change",
                            "Cannot undo extraordinary principal prepayment because an interest rate change was applied afterward.");
                }
            }
        }

        if (loan.getId() != null) {
            final Set<Long> snapshotHistoryIds = payload.rateHistoryIds != null ? new HashSet<>(payload.rateHistoryIds) : Set.of();
            final List<LoanRediscountRateHistory> rateHistory = rediscountRateHistoryRepository
                    .findByLoanIdOrderByEffectiveFromDateAscIdAsc(loan.getId());
            for (final LoanRediscountRateHistory rh : rateHistory) {
                if (rh.getId() != null && !snapshotHistoryIds.contains(rh.getId())) {
                    throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.undo.blocked.by.rate.change",
                            "Cannot undo extraordinary principal prepayment because a rediscount rate change was applied afterward.");
                }
            }
        }
    }

    private void restoreScheduleFromSnapshot(final Loan loan, final List<InstallmentSnapshot> snapshots) {
        if (snapshots == null || snapshots.isEmpty()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.invalid.snapshot",
                    "Cannot undo extraordinary principal prepayment because the schedule snapshot is empty.");
        }
        final Map<Integer, LoanRepaymentScheduleInstallment> existingByNumber = new HashMap<>();
        for (final LoanRepaymentScheduleInstallment inst : getRegularInstallments(loan)) {
            existingByNumber.put(inst.getInstallmentNumber(), inst);
        }

        for (final InstallmentSnapshot snap : snapshots) {
            final LoanRepaymentScheduleInstallment existing = existingByNumber.get(snap.installmentNumber);
            if (existing != null) {
                existing.updatePrincipal(snap.principal);
                existing.updateInterestCharged(snap.interestCharged);
            } else {
                final LoanRepaymentScheduleInstallment restored = new LoanRepaymentScheduleInstallment(loan, snap.installmentNumber,
                        LocalDate.parse(snap.fromDate), LocalDate.parse(snap.dueDate), snap.principal, snap.interestCharged,
                        BigDecimal.ZERO, BigDecimal.ZERO, snap.recalculatedInterestComponent, null);
                loan.addLoanRepaymentScheduleInstallment(restored);
            }
        }
        loan.getRepaymentScheduleInstallments().sort(
                Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber, Comparator.nullsLast(Integer::compareTo)));
    }

    private String serializeSnapshot(final Loan loan, final List<LoanRepaymentScheduleInstallment> regularInstallments) {
        final ScheduleSnapshotPayload payload = new ScheduleSnapshotPayload();
        payload.installments = new ArrayList<>(regularInstallments.size());
        for (final LoanRepaymentScheduleInstallment inst : regularInstallments) {
            final InstallmentSnapshot snap = new InstallmentSnapshot();
            snap.installmentNumber = inst.getInstallmentNumber();
            snap.fromDate = inst.getFromDate() != null ? inst.getFromDate().toString() : null;
            snap.dueDate = inst.getDueDate() != null ? inst.getDueDate().toString() : null;
            snap.principal = nonNull(inst.getPrincipal());
            snap.interestCharged = nonNull(inst.getInterestCharged());
            snap.feeChargesCharged = nonNull(inst.getFeeChargesCharged());
            snap.penaltyCharges = nonNull(inst.getPenaltyCharges());
            snap.recalculatedInterestComponent = inst.isRecalculatedInterestComponent();
            payload.installments.add(snap);
        }
        payload.rateVariationIds = loan.getActiveLoanTermVariations().stream()
                .filter(v -> v.getTermType().isInterestRateFromInstallment() && v.getId() != null).map(LoanTermVariations::getId).toList();
        if (loan.getId() != null) {
            payload.rateHistoryIds = rediscountRateHistoryRepository.findByLoanIdOrderByEffectiveFromDateAscIdAsc(loan.getId()).stream()
                    .map(LoanRediscountRateHistory::getId).filter(Objects::nonNull).toList();
        } else {
            payload.rateHistoryIds = List.of();
        }
        return GSON.toJson(payload);
    }

    private ScheduleSnapshotPayload deserializeSnapshot(final String json) {
        final ScheduleSnapshotPayload payload = GSON.fromJson(json, ScheduleSnapshotPayload.class);
        if (payload == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.invalid.snapshot",
                    "Stored schedule snapshot could not be parsed.");
        }
        return payload;
    }

    private void validateChronologicalOrder(final Loan loan, final LocalDate transactionDate) {
        LocalDate latestActiveDate = null;
        for (final LoanTransaction tx : loan.getLoanTransactions()) {
            if (tx.isReversed() || tx.isAccrual() || tx.isAccrualAdjustment()) {
                continue;
            }
            if (tx.getTransactionDate() != null && (latestActiveDate == null || tx.getTransactionDate().isAfter(latestActiveDate))) {
                latestActiveDate = tx.getTransactionDate();
            }
        }
        if (latestActiveDate != null && transactionDate.isBefore(latestActiveDate)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.extraordinary.prepayment.backdated.not.allowed",
                    "Extraordinary principal prepayment date cannot be earlier than the last active transaction date.", latestActiveDate);
        }
    }

    private BigDecimal resolveEffectiveAnnualRate(final Loan loan, final LocalDate installmentDueDate) {
        BigDecimal effectiveRate = resolveBaseAnnualRate(loan);
        LoanTermVariations latestMatch = null;
        for (final LoanTermVariations variation : loan.getActiveLoanTermVariations()) {
            if (!variation.getTermType().isInterestRateFromInstallment() || variation.getTermValue() == null
                    || variation.fetchTermApplicaDate() == null) {
                continue;
            }
            if (!variation.fetchTermApplicaDate().isAfter(installmentDueDate)) {
                if (latestMatch == null || variation.fetchTermApplicaDate().isAfter(latestMatch.fetchTermApplicaDate())
                        || (variation.fetchTermApplicaDate().isEqual(latestMatch.fetchTermApplicaDate()) && variation.getId() != null
                                && (latestMatch.getId() == null || variation.getId() > latestMatch.getId()))) {
                    latestMatch = variation;
                }
            }
        }
        if (latestMatch != null) {
            effectiveRate = latestMatch.getTermValue();
        }
        return effectiveRate;
    }

    private BigDecimal resolveBaseAnnualRate(final Loan loan) {
        final LoanProductRelatedDetail detail = loan.getLoanRepaymentScheduleDetail();
        if (detail == null) {
            return BigDecimal.ZERO;
        }
        if (detail.getAnnualNominalInterestRate() != null) {
            return detail.getAnnualNominalInterestRate();
        }
        final BigDecimal perPeriod = detail.getNominalInterestRatePerPeriod();
        if (perPeriod == null) {
            return BigDecimal.ZERO;
        }
        if (detail.getInterestPeriodFrequencyType() == PeriodFrequencyType.MONTHS) {
            return perPeriod.multiply(BigDecimal.valueOf(12));
        }
        return perPeriod;
    }

    private boolean isLoanRediscounted(final Long loanId) {
        if (loanId == null) {
            return false;
        }
        final Optional<LoanRediscountObligation> obligation = rediscountObligationRepository.findByLoanId(loanId);
        return obligation.isPresent() && !obligation.get().isCancelled();
    }

    private boolean isFlatInterest(final Loan loan) {
        final LoanProductRelatedDetail detail = loan.getLoanRepaymentScheduleDetail();
        return detail != null && detail.getInterestMethod() != null && detail.getInterestMethod().isFlat();
    }

    private List<LoanRepaymentScheduleInstallment> getRegularInstallments(final Loan loan) {
        return loan.getRepaymentScheduleInstallments().stream().filter(i -> !i.isDownPayment() && !i.isAdditional() && !i.isReAged())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber)).toList();
    }

    private int findFirstUnpaidIndex(final List<LoanRepaymentScheduleInstallment> regularInstallments) {
        for (int i = 0; i < regularInstallments.size(); i++) {
            if (!regularInstallments.get(i).isObligationsMet()) {
                return i;
            }
        }
        return -1;
    }

    private boolean hasOverdueUnpaidInstallment(final List<LoanRepaymentScheduleInstallment> regularInstallments,
            final LocalDate referenceDate) {
        if (referenceDate == null) {
            return false;
        }
        for (final LoanRepaymentScheduleInstallment inst : regularInstallments) {
            if (!inst.isObligationsMet() && inst.getDueDate() != null && inst.getDueDate().isBefore(referenceDate)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasOutstandingOverduePenaltyCharge(final Loan loan, final MonetaryCurrency currency) {
        if (loan.getCharges() == null) {
            return false;
        }
        for (final LoanCharge charge : loan.getCharges()) {
            if (charge.isActive() && charge.isOverdueInstallmentCharge() && charge.getAmountOutstanding(currency).isGreaterThanZero()) {
                return true;
            }
        }
        return false;
    }

    private boolean hasPercentageOfPrincipalInstallmentFee(final Loan loan) {
        if (loan.getCharges() == null) {
            return false;
        }
        for (final LoanCharge charge : loan.getCharges()) {
            if (charge.isActive() && charge.isInstalmentFee() && (charge.getChargeCalculation().isPercentageOfAmount()
                    || charge.getChargeCalculation().isPercentageOfAmountAndInterest())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasWaivedInstallmentCharge(final Loan loan, final MonetaryCurrency currency) {
        if (loan.getCharges() == null) {
            return false;
        }
        for (final LoanCharge charge : loan.getCharges()) {
            if (!charge.isActive() || !charge.isInstalmentFee()) {
                continue;
            }
            for (final LoanInstallmentCharge lic : charge.getLoanInstallmentCharge()) {
                if (lic.getAmountWaived(currency).isGreaterThanZero()) {
                    return true;
                }
            }
        }
        return false;
    }

    private BigDecimal calculateInstallmentDue(final LoanRepaymentScheduleInstallment inst, final MonetaryCurrency currency) {
        return inst.getPenaltyChargesOutstanding(currency).getAmount().add(inst.getFeeChargesOutstanding(currency).getAmount())
                .add(inst.getInterestOutstanding(currency).getAmount()).add(inst.getPrincipalOutstanding(currency).getAmount());
    }

    private boolean isAfterInChronologicalOrder(final LocalDate candidateDate, final Long candidateId, final LocalDate targetDate,
            final Long targetId) {
        if (candidateDate == null || targetDate == null) {
            return false;
        }
        if (candidateDate.isAfter(targetDate)) {
            return true;
        }
        if (candidateDate.isEqual(targetDate) && candidateId != null && targetId != null) {
            return candidateId > targetId;
        }
        return false;
    }

    private BigDecimal nonNull(final BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
