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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.loanaccount.data.ScheduleGeneratorDTO;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleTransactionProcessorFactory;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariationType;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
import org.apache.fineract.portfolio.loanaccount.domain.transactionprocessor.LoanRepaymentScheduleTransactionProcessor;
import org.apache.fineract.portfolio.loanaccount.loanschedule.data.LoanScheduleDTO;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanApplicationTerms;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanRepaymentScheduleHistory;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanRepaymentScheduleHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleGenerator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleGeneratorFactory;
import org.apache.fineract.portfolio.loanaccount.loanschedule.service.LoanScheduleHistoryWritePlatformService;
import org.apache.fineract.portfolio.loanaccount.mapper.LoanTermVariationsMapper;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchPayResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchRateChangeResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountActivationMode;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallmentRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationStatus;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountPrepaymentStrategy;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransaction;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransactionType;
import org.apache.fineract.portfolio.loanaccount.service.ILoanUtilService;
import org.apache.fineract.portfolio.loanaccount.service.LoanAccrualsProcessingService;
import org.apache.fineract.portfolio.loanaccount.service.LoanChargeService;
import org.apache.fineract.portfolio.loanaccount.service.ReprocessLoanTransactionsService;
import org.apache.fineract.portfolio.loanaccount.service.schedule.LoanScheduleComponent;
import org.apache.fineract.portfolio.paymentdetail.domain.PaymentDetail;
import org.apache.fineract.portfolio.paymentdetail.service.PaymentDetailWritePlatformService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LoanRediscountWritePlatformServiceImpl implements LoanRediscountWritePlatformService {

    private static final String PERM_ACTIVATE = "ACTIVATE_LOANREDISCOUNT";
    private static final String PERM_PAY = "PAY_LOANREDISCOUNT";
    private static final String PERM_REVERSE = "REVERSE_LOANREDISCOUNT";
    private static final String PERM_CHANGE_RATE = "CHANGERATE_LOANREDISCOUNT";

    private final PlatformSecurityContext context;
    private final FromJsonHelper fromApiJsonHelper;
    private final LoanRepositoryWrapper loanRepositoryWrapper;
    private final LoanRediscountObligationRepository obligationRepository;
    private final LoanRediscountInstallmentRepository installmentRepository;
    private final LoanRediscountTransactionRepository transactionRepository;
    private final LoanRediscountRateHistoryRepository rateHistoryRepository;
    private final LoanRediscountScheduleCalculator scheduleCalculator;
    private final LoanRediscountAccountingService accountingService;
    private final PaymentDetailWritePlatformService paymentDetailWritePlatformService;
    private final ILoanUtilService loanUtilService;
    private final LoanTermVariationsMapper loanTermVariationsMapper;
    private final LoanScheduleGeneratorFactory loanScheduleFactory;
    private final LoanRepaymentScheduleTransactionProcessorFactory transactionProcessorFactory;
    private final LoanScheduleComponent loanScheduleComponent;
    private final ReprocessLoanTransactionsService reprocessLoanTransactionsService;
    private final LoanScheduleHistoryWritePlatformService loanScheduleHistoryWritePlatformService;
    private final LoanRepaymentScheduleHistoryRepository loanRepaymentScheduleHistoryRepository;
    private final LoanChargeService loanChargeService;
    private final LoanAccrualsProcessingService loanAccrualsProcessingService;

    @Override
    @Transactional
    public void createObligationOnDisbursement(final Loan loan, final LocalDate disbursementDate, final boolean simultaneous) {
        if (loan == null || !loan.isRediscounted()) {
            return;
        }
        if (obligationRepository.findByLoanId(loan.getId()).isPresent()) {
            return;
        }

        final BigDecimal fundingRate = loan.getRediscountFundingRate() != null ? loan.getRediscountFundingRate()
                : loan.loanProduct().getRediscountFundingRate();
        if (fundingRate == null || fundingRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.funding.rate.required",
                    "Rediscounted loan requires a positive funding rate", loan.getId());
        }

        final BigDecimal clientRate = loan.getLoanRepaymentScheduleDetail().getAnnualNominalInterestRate();
        final LocalDate effectiveDate = disbursementDate != null ? disbursementDate : loan.getDisbursementDate();
        final Long userId = getCurrentUserIdIfPresent();

        rateHistoryRepository
                .save(LoanRediscountRateHistory.createNew(loan.getId(), effectiveDate, fundingRate, clientRate, false, userId, null));

        final BigDecimal mirrorPrincipal = resolveMirrorPrincipal(loan);
        final LoanRediscountActivationMode mode = LoanRediscountActivationMode.SIMULTANEOUS;
        final LoanRediscountObligationStatus status = LoanRediscountObligationStatus.ACTIVE;

        final LoanRediscountObligation obligation = LoanRediscountObligation.createNew(loan, loan.getFund(), status, mode, effectiveDate,
                mirrorPrincipal, fundingRate);

        final List<LoanRediscountInstallment> mirrorInstallments = scheduleCalculator.buildInitialMirrorInstallments(loan, obligation,
                fundingRate);
        obligation.getInstallments().addAll(mirrorInstallments);
        obligation.recomputeDerivedTotals();

        final LoanRediscountTransaction activationTx = LoanRediscountTransaction.createNew(obligation,
                LoanRediscountTransactionType.ACTIVATION, effectiveDate, mirrorPrincipal, BigDecimal.ZERO, BigDecimal.ZERO, mirrorPrincipal,
                null, null, null, "Simultaneous rediscount activation at loan disbursement");
        obligation.getTransactions().add(activationTx);

        obligationRepository.save(obligation);
    }

    @Override
    @Transactional(readOnly = true)
    public void validateCanUndoLoanDisbursal(final Loan loan) {
        if (loan == null || !loan.isRediscounted()) {
            return;
        }
        obligationRepository.findByLoanId(loan.getId()).ifPresent(obligation -> {
            final boolean hasActivePayments = transactionRepository.existsByObligationIdAndTransactionTypeEnumInAndReversedFalse(
                    obligation.getId(), List.of(LoanRediscountTransactionType.INSTALLMENT_PAYMENT.getValue(),
                            LoanRediscountTransactionType.PREPAYMENT.getValue()));
            if (hasActivePayments) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.has.active.payments",
                        "Cannot undo loan disbursal while the rediscount obligation has active payments or prepayments", loan.getId());
            }
        });
    }

    @Override
    @Transactional
    public void handleUndoLoanDisbursal(final Loan loan) {
        if (loan == null || !loan.isRediscounted()) {
            return;
        }
        validateCanUndoLoanDisbursal(loan);

        obligationRepository.findByLoanId(loan.getId()).ifPresent(obligation -> {
            final LocalDate reversalDate = currentBusinessDateOrFallback(loan.getDisbursementDate());
            final List<LoanRediscountTransaction> txs = transactionRepository
                    .findByObligationIdOrderByTransactionDateAscIdAsc(obligation.getId());
            for (final LoanRediscountTransaction tx : txs) {
                if (tx.isNotReversed() && tx.getTransactionType().isActivation() && StringUtils.isNotBlank(tx.getJournalTransactionId())) {
                    accountingService.reverseJournalEntries(loan, tx, reversalDate);
                    tx.setReversed(true);
                }
            }
            obligationRepository.delete(obligation);
            obligationRepository.flush();
        });

        rateHistoryRepository.deleteByLoanId(loan.getId());
    }

    @Override
    @Transactional
    public CommandProcessingResult activateObligation(final Long loanId, final JsonCommand command) {
        validatePermission(PERM_ACTIVATE);
        final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId, true);
        final LoanRediscountObligation obligation = findObligationOrThrow(loanId);

        if (!obligation.isPendingActivation()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.not.pending.activation",
                    "Rediscount obligation is not pending activation", loanId);
        }

        final LocalDate activatedOnDate = extractLocalDate(command, "activatedOnDate",
                extractLocalDate(command, "transactionDate", currentBusinessDateOrFallback(loan.getDisbursementDate())));
        if (loan.getDisbursementDate() != null && activatedOnDate.isBefore(loan.getDisbursementDate())) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.activation.before.disbursement",
                    "Rediscount activation date cannot precede loan disbursement date", activatedOnDate);
        }

        final Map<String, Object> changes = new LinkedHashMap<>();
        final PaymentDetail paymentDetail = paymentDetailWritePlatformService.createAndPersistPaymentDetail(command, changes);
        final String referenceNumber = extractString(command, "referenceNumber");
        final String note = extractString(command, "note");

        final LoanRediscountTransaction activationTx = LoanRediscountTransaction.createNew(obligation,
                LoanRediscountTransactionType.ACTIVATION, activatedOnDate, obligation.getPrincipalAmount(), BigDecimal.ZERO,
                BigDecimal.ZERO, obligation.getPrincipalAmount(), paymentDetail, referenceNumber, null, note);
        obligation.getTransactions().add(activationTx);
        transactionRepository.saveAndFlush(activationTx);

        final String journalTxId = accountingService.postActivationEntries(loan, activationTx, paymentDetail);
        activationTx.setJournalTransactionId(journalTxId);
        obligation.setActivationJournalTxId(journalTxId);
        obligation.setStatusEnum(LoanRediscountObligationStatus.ACTIVE.getValue());
        obligation.setActivatedOnDate(activatedOnDate);
        obligationRepository.save(obligation);

        return new CommandProcessingResultBuilder() //
                .withEntityId(obligation.getId()) //
                .withSubEntityId(activationTx.getId()) //
                .withLoanId(loanId) //
                .with(changes) //
                .build();
    }

    @Override
    @Transactional
    public CommandProcessingResult payInstallments(final Long loanId, final JsonCommand command) {
        validatePermission(PERM_PAY);
        final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId, true);
        final LoanRediscountObligation obligation = findObligationOrThrow(loanId);

        if (!obligation.isActive()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.obligation.not.active",
                    "Rediscount obligation must be active to register payments", loanId);
        }

        final LocalDate transactionDate = extractLocalDate(command, "transactionDate", currentBusinessDateOrFallback(null));
        validateTransactionDate(obligation, transactionDate);

        final List<Long> requestedInstallmentIds = extractLongList(command, "installmentIds");
        final BigDecimal requestedAmount = extractBigDecimal(command, "transactionAmount");

        final List<LoanRediscountInstallment> candidates = resolvePaymentCandidates(obligation, requestedInstallmentIds);
        if (candidates.isEmpty()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.no.pending.installments",
                    "No pending mirror installments available for payment", loanId);
        }

        final BigDecimal maxDue = candidates.stream().map(LoanRediscountInstallment::getTotalOutstanding).reduce(BigDecimal.ZERO,
                BigDecimal::add);

        BigDecimal totalPrincipalPaid = BigDecimal.ZERO;
        BigDecimal totalInterestPaid = BigDecimal.ZERO;

        if (requestedAmount == null) {
            if (requestedInstallmentIds.isEmpty()) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.payment.amount.or.installments.required",
                        "Either transactionAmount or installmentIds must be provided", loanId);
            }
            for (final LoanRediscountInstallment inst : candidates) {
                final BigDecimal pDue = inst.getPrincipalOutstanding();
                final BigDecimal iDue = inst.getInterestOutstanding();
                inst.applyPayment(pDue, iDue, transactionDate);
                totalPrincipalPaid = totalPrincipalPaid.add(pDue);
                totalInterestPaid = totalInterestPaid.add(iDue);
            }
        } else {
            if (requestedAmount.compareTo(BigDecimal.ZERO) <= 0) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.payment.amount.must.be.positive",
                        "Payment amount must be greater than zero", requestedAmount);
            }
            if (requestedAmount.compareTo(maxDue) > 0) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.payment.exceeds.due",
                        "Payment amount exceeds total due for selected installments; use prepay for extra principal", requestedAmount,
                        maxDue);
            }
            BigDecimal remaining = requestedAmount;
            for (final LoanRediscountInstallment inst : candidates) {
                if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
                final BigDecimal iPaid = remaining.min(inst.getInterestOutstanding());
                remaining = remaining.subtract(iPaid);
                final BigDecimal pPaid = remaining.min(inst.getPrincipalOutstanding());
                remaining = remaining.subtract(pPaid);
                inst.applyPayment(pPaid, iPaid, transactionDate);
                totalPrincipalPaid = totalPrincipalPaid.add(pPaid);
                totalInterestPaid = totalInterestPaid.add(iPaid);
            }
        }

        final BigDecimal totalPaid = totalPrincipalPaid.add(totalInterestPaid);
        if (totalPaid.compareTo(BigDecimal.ZERO) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.payment.amount.must.be.positive",
                    "Payment amount must be greater than zero");
        }

        obligation.recomputeDerivedTotals();

        final Map<String, Object> changes = new LinkedHashMap<>();
        final PaymentDetail paymentDetail = paymentDetailWritePlatformService.createAndPersistPaymentDetail(command, changes);
        final String referenceNumber = extractString(command, "referenceNumber");
        final String note = extractString(command, "note");

        final LoanRediscountTransaction tx = LoanRediscountTransaction.createNew(obligation,
                LoanRediscountTransactionType.INSTALLMENT_PAYMENT, transactionDate, totalPaid, totalPrincipalPaid, totalInterestPaid,
                obligation.getPrincipalOutstanding(), paymentDetail, referenceNumber, null, note);
        obligation.getTransactions().add(tx);
        transactionRepository.saveAndFlush(tx);

        final String journalTxId = accountingService.postPaymentEntries(loan, tx, paymentDetail);
        tx.setJournalTransactionId(journalTxId);
        obligationRepository.save(obligation);

        return new CommandProcessingResultBuilder() //
                .withEntityId(obligation.getId()) //
                .withSubEntityId(tx.getId()) //
                .withLoanId(loanId) //
                .with(changes) //
                .build();
    }

    @Override
    @Transactional
    public CommandProcessingResult prepayObligation(final Long loanId, final JsonCommand command) {
        validatePermission(PERM_PAY);
        final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId, true);
        final LoanRediscountObligation obligation = findObligationOrThrow(loanId);

        if (!obligation.isActive()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.obligation.not.active",
                    "Rediscount obligation must be active to register prepayments", loanId);
        }

        final LocalDate transactionDate = extractLocalDate(command, "transactionDate", currentBusinessDateOrFallback(null));
        validateTransactionDate(obligation, transactionDate);

        final String strategyRaw = extractString(command, "recalculationStrategy");
        final LoanRediscountPrepaymentStrategy strategy = LoanRediscountPrepaymentStrategy.fromString(strategyRaw);

        BigDecimal interestPaid = extractBigDecimal(command, "interestAmount");
        if (interestPaid == null) {
            interestPaid = BigDecimal.ZERO;
        }
        BigDecimal extraPrincipalPaid = extractBigDecimal(command, "principalAmount");
        final BigDecimal transactionAmount = extractBigDecimal(command, "transactionAmount");
        if (extraPrincipalPaid == null && transactionAmount != null) {
            extraPrincipalPaid = transactionAmount.subtract(interestPaid);
        }

        if (extraPrincipalPaid == null || extraPrincipalPaid.compareTo(BigDecimal.ZERO) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.prepayment.principal.must.be.positive",
                    "Prepayment principal must be greater than zero");
        }
        if (interestPaid.compareTo(BigDecimal.ZERO) < 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.prepayment.interest.negative",
                    "Prepayment interest portion cannot be negative");
        }
        if (extraPrincipalPaid.compareTo(obligation.getPrincipalOutstanding()) > 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.prepayment.exceeds.outstanding",
                    "Prepayment principal exceeds outstanding rediscount principal", extraPrincipalPaid,
                    obligation.getPrincipalOutstanding());
        }
        if (interestPaid.compareTo(obligation.getInterestOutstanding()) > 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.prepayment.interest.exceeds.outstanding",
                    "Prepayment interest exceeds outstanding rediscount interest", interestPaid, obligation.getInterestOutstanding());
        }

        if (interestPaid.compareTo(BigDecimal.ZERO) > 0) {
            applyInterestFifo(obligation.getInstallments(), interestPaid, transactionDate);
        }

        obligation.setPrincipalOutstanding(obligation.getPrincipalOutstanding().subtract(extraPrincipalPaid));
        scheduleCalculator.recalculateAfterPrepayment(obligation, loan, extraPrincipalPaid, strategy);
        obligation.recomputeDerivedTotals();

        final BigDecimal totalPaid = extraPrincipalPaid.add(interestPaid);
        final Map<String, Object> changes = new LinkedHashMap<>();
        final PaymentDetail paymentDetail = paymentDetailWritePlatformService.createAndPersistPaymentDetail(command, changes);
        final String referenceNumber = extractString(command, "referenceNumber");
        final String note = extractString(command, "note");

        final LoanRediscountTransaction tx = LoanRediscountTransaction.createNew(obligation, LoanRediscountTransactionType.PREPAYMENT,
                transactionDate, totalPaid, extraPrincipalPaid, interestPaid, obligation.getPrincipalOutstanding(), paymentDetail,
                referenceNumber, strategy.name(), note);
        obligation.getTransactions().add(tx);
        transactionRepository.saveAndFlush(tx);

        final String journalTxId = accountingService.postPaymentEntries(loan, tx, paymentDetail);
        tx.setJournalTransactionId(journalTxId);
        obligationRepository.save(obligation);

        return new CommandProcessingResultBuilder() //
                .withEntityId(obligation.getId()) //
                .withSubEntityId(tx.getId()) //
                .withLoanId(loanId) //
                .with(changes) //
                .build();
    }

    @Override
    @Transactional
    public CommandProcessingResult undoTransaction(final Long loanId, final Long txId) {
        validatePermission(PERM_REVERSE);
        final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId, true);
        final LoanRediscountObligation obligation = findObligationOrThrow(loanId);

        final LoanRediscountTransaction tx = obligation.getTransactions().stream().filter(t -> txId.equals(t.getId())).findFirst()
                .orElseThrow(() -> new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.transaction.not.found",
                        "Rediscount transaction not found for loan", loanId, txId));

        if (tx.isReversed()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.transaction.already.reversed",
                    "Rediscount transaction is already reversed", txId);
        }

        final List<LoanRediscountTransaction> activeOrdered = obligation.getTransactions().stream()
                .filter(LoanRediscountTransaction::isNotReversed).sorted(Comparator.comparing(LoanRediscountTransaction::getTransactionDate)
                        .thenComparing(LoanRediscountTransaction::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (activeOrdered.isEmpty() || !txId.equals(activeOrdered.get(activeOrdered.size() - 1).getId())) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.reverse.must.be.lifo",
                    "Only the latest active rediscount transaction can be reversed", txId);
        }

        final LocalDate reversalDate = currentBusinessDateOrFallback(tx.getTransactionDate());

        if (tx.getTransactionType().isActivation()) {
            if (obligation.getActivationMode() == LoanRediscountActivationMode.SIMULTANEOUS) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.cannot.undo.simultaneous.activation",
                        "Simultaneous rediscount activation can only be reversed by undoing loan disbursal", loanId);
            }
            accountingService.reverseJournalEntries(loan, tx, reversalDate);
            tx.setReversed(true);
            obligation.setStatusEnum(LoanRediscountObligationStatus.PENDING_ACTIVATION.getValue());
            obligation.setActivatedOnDate(null);
            obligation.setActivationJournalTxId(null);
        } else if (tx.getTransactionType().isInstallmentPayment()) {
            accountingService.reverseJournalEntries(loan, tx, reversalDate);
            tx.setReversed(true);
            undoInstallmentPayment(obligation, tx.getPrincipalPortion(), tx.getInterestPortion());
            obligation.recomputeDerivedTotals();
        } else if (tx.getTransactionType().isPrepayment()) {
            accountingService.reverseJournalEntries(loan, tx, reversalDate);
            tx.setReversed(true);
            rebuildScheduleFromRemainingTransactions(obligation, loan);
        }

        obligationRepository.save(obligation);

        return new CommandProcessingResultBuilder() //
                .withEntityId(obligation.getId()) //
                .withSubEntityId(tx.getId()) //
                .withLoanId(loanId) //
                .build();
    }

    @Override
    @Transactional
    public CommandProcessingResult changeRate(final Long loanId, final JsonCommand command) {
        validatePermission(PERM_CHANGE_RATE);
        final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId, true);
        final LoanRediscountObligation obligation = findObligationOrThrow(loanId);

        final LocalDate effectiveFromDate = extractLocalDate(command, "effectiveFromDate", null);
        final BigDecimal newFundingAnnualRate = extractBigDecimal(command, "newFundingAnnualRate");
        final Boolean passToClient = extractBoolean(command, "passToClient", Boolean.FALSE);

        if (effectiveFromDate == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.effective.date.required",
                    "effectiveFromDate is required for rate change");
        }
        if (newFundingAnnualRate == null || newFundingAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.funding.rate.must.be.positive",
                    "newFundingAnnualRate must be greater than zero");
        }

        applyRateChangeToObligation(obligation, loan, effectiveFromDate, newFundingAnnualRate, Boolean.TRUE.equals(passToClient), true);

        return new CommandProcessingResultBuilder() //
                .withEntityId(obligation.getId()) //
                .withLoanId(loanId) //
                .build();
    }

    @Override
    @Transactional
    public CommandProcessingResult changeClientRate(final Long loanId, final JsonCommand command) {
        validatePermission(PERM_CHANGE_RATE);
        final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId, true);
        final LoanRediscountObligation obligation = findObligationOrThrow(loanId);

        final LocalDate effectiveFromDate = extractLocalDate(command, "effectiveFromDate", null);
        final BigDecimal newClientAnnualRate = extractBigDecimal(command, "newClientAnnualRate");

        if (effectiveFromDate == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.effective.date.required",
                    "effectiveFromDate is required for client rate change");
        }
        if (newClientAnnualRate == null || newClientAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.client.rate.must.be.positive",
                    "newClientAnnualRate must be greater than zero");
        }

        applyClientRateChangeToObligation(obligation, loan, effectiveFromDate, newClientAnnualRate, true);

        return new CommandProcessingResultBuilder() //
                .withEntityId(obligation.getId()) //
                .withLoanId(loanId) //
                .build();
    }

    @Override
    @Transactional
    public RediscountBatchPayResultData batchPayInstallments(final JsonCommand command) {
        validatePermission(PERM_PAY);

        final List<Long> installmentIds = extractLongList(command, "installmentIds");
        if (installmentIds.isEmpty()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.batch.installments.required",
                    "installmentIds cannot be empty for batch payment");
        }

        final LocalDate transactionDate = extractLocalDate(command, "transactionDate", currentBusinessDateOrFallback(null));
        final String batchReference = StringUtils.defaultIfBlank(extractString(command, "referenceNumber"), "RDBATCH-" + transactionDate);
        final String note = extractString(command, "note");

        final List<LoanRediscountInstallment> fetched = installmentRepository.findByIdIn(installmentIds);
        if (fetched.size() != new HashSet<>(installmentIds).size()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.installment.not.found",
                    "One or more rediscount installments were not found");
        }

        final Map<Long, List<LoanRediscountInstallment>> byObligation = new LinkedHashMap<>();
        fetched.stream().sorted(Comparator.comparing((LoanRediscountInstallment i) -> i.getObligation().getId())
                .thenComparing(LoanRediscountInstallment::getInstallmentNumber)).forEach(inst -> {
                    final LoanRediscountObligation obligation = inst.getObligation();
                    if (!obligation.isActive()) {
                        throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.obligation.not.active",
                                "Rediscount obligation must be active for batch payment", obligation.getLoan().getId());
                    }
                    if (inst.isObligationsMet()) {
                        throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.installment.already.paid",
                                "Installment is already paid", inst.getId());
                    }
                    validateTransactionDate(obligation, transactionDate);
                    byObligation.computeIfAbsent(obligation.getId(), k -> new ArrayList<>()).add(inst);
                });

        BigDecimal grandPrincipal = BigDecimal.ZERO;
        BigDecimal grandInterest = BigDecimal.ZERO;
        final List<Long> txIds = new ArrayList<>();
        final List<String> journalTxIds = new ArrayList<>();

        for (final List<LoanRediscountInstallment> group : byObligation.values()) {
            final LoanRediscountObligation obligation = group.get(0).getObligation();
            final Loan loan = obligation.getLoan();

            BigDecimal groupPrincipal = BigDecimal.ZERO;
            BigDecimal groupInterest = BigDecimal.ZERO;
            for (final LoanRediscountInstallment inst : group) {
                final BigDecimal pDue = inst.getPrincipalOutstanding();
                final BigDecimal iDue = inst.getInterestOutstanding();
                inst.applyPayment(pDue, iDue, transactionDate);
                groupPrincipal = groupPrincipal.add(pDue);
                groupInterest = groupInterest.add(iDue);
            }

            final BigDecimal groupTotal = groupPrincipal.add(groupInterest);
            if (groupTotal.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            obligation.recomputeDerivedTotals();

            final PaymentDetail paymentDetail = paymentDetailWritePlatformService.createAndPersistPaymentDetail(command,
                    new LinkedHashMap<>());
            final LoanRediscountTransaction tx = LoanRediscountTransaction.createNew(obligation,
                    LoanRediscountTransactionType.INSTALLMENT_PAYMENT, transactionDate, groupTotal, groupPrincipal, groupInterest,
                    obligation.getPrincipalOutstanding(), paymentDetail, batchReference, null, note);
            obligation.getTransactions().add(tx);
            transactionRepository.saveAndFlush(tx);

            final String journalTxId = accountingService.postPaymentEntries(loan, tx, paymentDetail);
            tx.setJournalTransactionId(journalTxId);
            obligationRepository.save(obligation);

            grandPrincipal = grandPrincipal.add(groupPrincipal);
            grandInterest = grandInterest.add(groupInterest);
            txIds.add(tx.getId());
            if (journalTxId != null) {
                journalTxIds.add(journalTxId);
            }
        }

        return new RediscountBatchPayResultData(batchReference, transactionDate, byObligation.size(), fetched.size(), grandPrincipal,
                grandInterest, grandPrincipal.add(grandInterest), txIds, journalTxIds);
    }

    @Override
    @Transactional
    public RediscountBatchRateChangeResultData batchChangeRate(final JsonCommand command) {
        validatePermission(PERM_CHANGE_RATE);

        final Long fundId = extractLong(command, "fundId");
        final Long productId = extractLong(command, "productId");
        final List<Long> loanIdsFilter = extractLongList(command, "loanIds");
        final LocalDate effectiveFromDate = extractLocalDate(command, "effectiveFromDate", null);
        final BigDecimal newFundingAnnualRate = extractBigDecimal(command, "newFundingAnnualRate");
        final boolean passToClient = Boolean.TRUE.equals(extractBoolean(command, "passToClient", Boolean.FALSE));

        if (effectiveFromDate == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.effective.date.required",
                    "effectiveFromDate is required for batch rate change");
        }
        if (newFundingAnnualRate == null || newFundingAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.funding.rate.must.be.positive",
                    "newFundingAnnualRate must be greater than zero");
        }

        final List<LoanRediscountObligation> candidates = obligationRepository.findFiltered(fundId, productId,
                List.of(LoanRediscountObligationStatus.PENDING_ACTIVATION.getValue(), LoanRediscountObligationStatus.ACTIVE.getValue()));

        final Set<Long> loanFilterSet = new HashSet<>(loanIdsFilter);
        int matched = 0;
        int updated = 0;
        int skipped = 0;
        final List<Long> updatedLoanIds = new ArrayList<>();

        for (final LoanRediscountObligation obligation : candidates) {
            final Loan loan = obligation.getLoan();
            if (!loanFilterSet.isEmpty() && !loanFilterSet.contains(loan.getId())) {
                continue;
            }
            matched++;
            final boolean applied = applyRateChangeToObligation(obligation, loan, effectiveFromDate, newFundingAnnualRate, passToClient,
                    false);
            if (applied) {
                updated++;
                updatedLoanIds.add(loan.getId());
            } else {
                skipped++;
            }
        }

        return new RediscountBatchRateChangeResultData(effectiveFromDate, newFundingAnnualRate, passToClient, matched, updated, skipped,
                updatedLoanIds);
    }

    @Override
    @Transactional
    public RediscountBatchRateChangeResultData batchChangeClientRate(final JsonCommand command) {
        validatePermission(PERM_CHANGE_RATE);

        final Long fundId = extractLong(command, "fundId");
        final Long productId = extractLong(command, "productId");
        final Long clientTypeId = extractLong(command, "clientTypeId");
        final List<Long> loanIdsFilter = extractLongList(command, "loanIds");
        final LocalDate effectiveFromDate = extractLocalDate(command, "effectiveFromDate", null);
        final BigDecimal newClientAnnualRate = extractBigDecimal(command, "newClientAnnualRate");

        if (effectiveFromDate == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.effective.date.required",
                    "effectiveFromDate is required for batch client rate change");
        }
        if (newClientAnnualRate == null || newClientAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.client.rate.must.be.positive",
                    "newClientAnnualRate must be greater than zero");
        }

        final List<LoanRediscountObligation> candidates = obligationRepository.findFilteredWithClientType(fundId, productId, clientTypeId,
                List.of(LoanRediscountObligationStatus.PENDING_ACTIVATION.getValue(), LoanRediscountObligationStatus.ACTIVE.getValue()));

        final Set<Long> loanFilterSet = new HashSet<>(loanIdsFilter);
        int matched = 0;
        int updated = 0;
        int skipped = 0;
        final List<Long> updatedLoanIds = new ArrayList<>();

        for (final LoanRediscountObligation obligation : candidates) {
            final Loan loan = obligation.getLoan();
            if (!loanFilterSet.isEmpty() && !loanFilterSet.contains(loan.getId())) {
                continue;
            }
            matched++;
            final boolean applied = applyClientRateChangeToObligation(obligation, loan, effectiveFromDate, newClientAnnualRate, false);
            if (applied) {
                updated++;
                updatedLoanIds.add(loan.getId());
            } else {
                skipped++;
            }
        }

        return new RediscountBatchRateChangeResultData(effectiveFromDate, null, newClientAnnualRate, true, matched, updated, skipped,
                updatedLoanIds);
    }

    private boolean applyClientRateChangeToObligation(final LoanRediscountObligation obligation, final Loan loan,
            final LocalDate effectiveFromDate, final BigDecimal newClientAnnualRate, final boolean failIfNoEligibleInstallment) {
        if (loan == null || !loan.isRediscounted()) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.not.rediscounted",
                        "Loan is not a rediscounted loan", loan != null ? loan.getId() : null);
            }
            return false;
        }

        if (!obligation.isActive() && !obligation.isPendingActivation()) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.obligation.closed.or.cancelled",
                        "Cannot change client rate on closed or cancelled rediscount obligation", loan.getId());
            }
            return false;
        }

        if (loan.isProgressiveSchedule()) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.progressive.rate.change.not.supported",
                        "Changing client rate on progressive rediscounted loan schedules is not supported", loan.getId());
            }
            return false;
        }

        if (newClientAnnualRate == null || newClientAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.client.rate.must.be.positive",
                        "newClientAnnualRate must be greater than zero");
            }
            return false;
        }

        final BigDecimal currentFundingRate = obligation.getCurrentFundingRate();
        if (currentFundingRate != null && newClientAnnualRate.compareTo(currentFundingRate) < 0) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.client.rate.below.funding.rate",
                        "New client annual rate cannot be lower than current rediscount funding rate", newClientAnnualRate,
                        currentFundingRate);
            }
            return false;
        }

        final LoanRepaymentScheduleInstallment targetClientInstallment = LoanRediscountScheduleCalculator
                .findTargetClientInstallmentForRateChange(loan, effectiveFromDate);

        final LocalDate rateLookupDate = targetClientInstallment != null ? targetClientInstallment.getFromDate() : effectiveFromDate;
        final BigDecimal currentClientRate = resolveCurrentClientRate(loan, rateLookupDate);
        if (currentClientRate != null && newClientAnnualRate.compareTo(currentClientRate) == 0) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.client.rate.unchanged",
                        "New client annual rate matches current client annual rate", newClientAnnualRate);
            }
            return false;
        }

        if (targetClientInstallment == null) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.no.eligible.installment.for.rate.change",
                        "No unpaid client installment eligible for client rate change from " + effectiveFromDate, loan.getId());
            }
            return false;
        }

        regenerateClientScheduleForRateChange(loan, targetClientInstallment, newClientAnnualRate);

        rateHistoryRepository.save(LoanRediscountRateHistory.createNew(loan.getId(), targetClientInstallment.getFromDate(),
                currentFundingRate, newClientAnnualRate, true, getCurrentUserIdIfPresent(), null));
        loanRepositoryWrapper.saveAndFlush(loan);
        return true;
    }

    private boolean applyRateChangeToObligation(final LoanRediscountObligation obligation, final Loan loan,
            final LocalDate effectiveFromDate, final BigDecimal newFundingAnnualRate, final boolean passToClient,
            final boolean failIfNoEligibleInstallment) {
        if (!obligation.isActive() && !obligation.isPendingActivation()) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.obligation.closed.or.cancelled",
                        "Cannot change rate on closed or cancelled rediscount obligation", loan.getId());
            }
            return false;
        }

        final BigDecimal currentFundingRate = obligation.getCurrentFundingRate();
        if (currentFundingRate != null && newFundingAnnualRate.compareTo(currentFundingRate) == 0) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.rate.unchanged",
                        "New funding annual rate matches current funding annual rate", newFundingAnnualRate);
            }
            return false;
        }

        if (passToClient && loan.isProgressiveSchedule()) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.progressive.rate.change.not.supported",
                        "Passing rediscount funding rate changes to progressive loan schedules is not supported", loan.getId());
            }
            return false;
        }

        final List<LoanRediscountInstallment> sortedInstallments = obligation.getInstallments().stream()
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();

        final LoanRediscountInstallment targetInstallment = LoanRediscountScheduleCalculator
                .findTargetInstallmentForRateChange(sortedInstallments, loan, effectiveFromDate, passToClient);
        if (targetInstallment == null) {
            if (failIfNoEligibleInstallment) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.no.eligible.installment.for.rate.change",
                        "No unpaid mirror installment eligible for rate change from " + effectiveFromDate, loan.getId());
            }
            return false;
        }

        final BigDecimal currentClientRate = resolveCurrentClientRate(loan, targetInstallment.getFromDate());
        final BigDecimal currentMargin = currentClientRate.subtract(currentFundingRate);
        final BigDecimal newClientRate;

        if (passToClient) {
            newClientRate = newFundingAnnualRate.add(currentMargin);
            if (newClientRate.compareTo(BigDecimal.ZERO) <= 0 || newFundingAnnualRate.compareTo(newClientRate) > 0) {
                if (failIfNoEligibleInstallment) {
                    throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.invalid.client.rate",
                            "Computed client annual rate is invalid", newClientRate);
                }
                return false;
            }
            regenerateClientScheduleForRateChange(loan, targetInstallment, newClientRate);
        } else {
            if (newFundingAnnualRate.compareTo(currentClientRate) > 0) {
                if (failIfNoEligibleInstallment) {
                    throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.funding.rate.exceeds.client.rate",
                            "New funding annual rate cannot exceed client annual rate when passToClient is false", newFundingAnnualRate,
                            currentClientRate);
                }
                return false;
            }
            newClientRate = currentClientRate;
        }

        scheduleCalculator.recalculateForRateChange(obligation, loan, targetInstallment.getInstallmentNumber(), newFundingAnnualRate);

        loan.setRediscountFundingRate(newFundingAnnualRate);
        obligation.setCurrentFundingRate(newFundingAnnualRate);
        obligation.recomputeDerivedTotals();

        rateHistoryRepository.save(LoanRediscountRateHistory.createNew(loan.getId(), targetInstallment.getFromDate(), newFundingAnnualRate,
                newClientRate, passToClient, getCurrentUserIdIfPresent(), null));
        if (passToClient) {
            loanRepositoryWrapper.saveAndFlush(loan);
        }
        obligationRepository.save(obligation);
        return true;
    }

    private void regenerateClientScheduleForRateChange(final Loan loan, final LoanRediscountInstallment targetMirrorInstallment,
            final BigDecimal newClientRate) {
        final LoanRepaymentScheduleInstallment targetClientInstallment = loan.getRepaymentScheduleInstallments().stream()
                .filter(ci -> !ci.isDownPayment() && !ci.isAdditional()
                        && targetMirrorInstallment.getInstallmentNumber().equals(ci.getInstallmentNumber()))
                .findFirst().orElse(null);

        if (targetClientInstallment == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.no.eligible.installment.for.rate.change",
                    "No unpaid client installment eligible for rate change from " + targetMirrorInstallment.getFromDate(), loan.getId());
        }
        regenerateClientScheduleForRateChange(loan, targetClientInstallment, newClientRate);
    }

    private void regenerateClientScheduleForRateChange(final Loan loan, final LoanRepaymentScheduleInstallment targetClientInstallment,
            final BigDecimal newClientRate) {
        if (loan.isProgressiveSchedule()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.progressive.rate.change.not.supported",
                    "Passing rediscount funding rate changes to progressive loan schedules is not supported", loan.getId());
        }

        if (targetClientInstallment == null
                || !LoanRediscountScheduleCalculator.isClientInstallmentCompletelyUnpaid(targetClientInstallment)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.no.eligible.installment.for.rate.change",
                    "No unpaid client installment eligible for rate change from "
                            + (targetClientInstallment != null ? targetClientInstallment.getFromDate() : null),
                    loan.getId());
        }

        final LocalDate rescheduleFromDueDate = targetClientInstallment.getDueDate();
        final List<LoanRepaymentScheduleInstallment> regularBefore = loan.getRepaymentScheduleInstallments().stream()
                .filter(ci -> !ci.isDownPayment() && !ci.isAdditional())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber)).toList();
        final BigDecimal expectedTotalPrincipal = regularBefore.stream().map(ci -> nonNull(ci.getPrincipal())).reduce(BigDecimal.ZERO,
                BigDecimal::add);
        final Map<Integer, RetainedInstallmentSnapshot> retainedSnapshot = new LinkedHashMap<>();
        for (final LoanRepaymentScheduleInstallment ci : regularBefore) {
            if (ci.getDueDate() != null && ci.getDueDate().isBefore(rescheduleFromDueDate)) {
                retainedSnapshot.put(ci.getInstallmentNumber(), new RetainedInstallmentSnapshot(ci.getFromDate(), ci.getDueDate(),
                        nonNull(ci.getPrincipal()), nonNull(ci.getInterestCharged())));
            }
        }

        final Collection<LoanRepaymentScheduleHistory> history = loanScheduleHistoryWritePlatformService
                .createLoanScheduleArchive(loan.getRepaymentScheduleInstallments(), loan, null);
        if (history != null && !history.isEmpty()) {
            loanRepaymentScheduleHistoryRepository.saveAll(history);
        }

        for (final LoanTermVariations existing : loan.getActiveLoanTermVariations()) {
            if ((existing.getTermType().isInterestRateFromInstallment() || existing.getTermType().isEMIAmountVariation())
                    && existing.fetchTermApplicaDate() != null && !existing.fetchTermApplicaDate().isBefore(rescheduleFromDueDate)) {
                existing.markAsInactive();
            }
        }

        final LoanTermVariations newVariation = new LoanTermVariations(LoanTermVariationType.INTEREST_RATE_FROM_INSTALLMENT.getValue(),
                rescheduleFromDueDate, newClientRate, null, false, loan);
        loan.getLoanTermVariations().add(newVariation);

        final ScheduleGeneratorDTO scheduleGeneratorDTO = loanUtilService.buildScheduleGeneratorDTO(loan, rescheduleFromDueDate);
        final LoanApplicationTerms loanApplicationTerms = loanTermVariationsMapper.constructLoanApplicationTerms(scheduleGeneratorDTO,
                loan);
        final MathContext mathContext = MoneyHelper.getMathContext();
        final LoanRepaymentScheduleTransactionProcessor processor = transactionProcessorFactory
                .determineProcessor(loan.transactionProcessingStrategy());
        final LoanScheduleGenerator generator = loanScheduleFactory.create(loanApplicationTerms.getLoanScheduleType(),
                loanApplicationTerms.getInterestMethod());
        final LoanScheduleDTO loanScheduleDTO = generator.rescheduleNextInstallments(mathContext, loanApplicationTerms, loan,
                loanApplicationTerms.getHolidayDetailDTO(), processor, rescheduleFromDueDate);

        if (loanScheduleDTO.getInstallments() != null) {
            loanScheduleComponent.updateLoanSchedule(loan, loanScheduleDTO.getInstallments());
        } else if (loanScheduleDTO.getLoanScheduleModel() != null) {
            loanScheduleComponent.updateLoanSchedule(loan, loanScheduleDTO.getLoanScheduleModel());
        }

        loanAccrualsProcessingService.reprocessExistingAccruals(loan, true);
        loanChargeService.recalculateAllCharges(loan);
        reprocessLoanTransactionsService.reprocessTransactions(loan);

        validateRegeneratedClientScheduleInvariants(loan, expectedTotalPrincipal, retainedSnapshot);
    }

    private void validateRegeneratedClientScheduleInvariants(final Loan loan, final BigDecimal expectedTotalPrincipal,
            final Map<Integer, RetainedInstallmentSnapshot> retainedSnapshot) {
        final List<LoanRepaymentScheduleInstallment> regularAfter = loan.getRepaymentScheduleInstallments().stream()
                .filter(ci -> !ci.isDownPayment() && !ci.isAdditional())
                .sorted(Comparator.comparing(LoanRepaymentScheduleInstallment::getInstallmentNumber)).toList();

        if (regularAfter.isEmpty()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.schedule.regeneration.empty",
                    "Regenerated client repayment schedule cannot be empty", loan.getId());
        }

        BigDecimal actualTotalPrincipal = BigDecimal.ZERO;
        final Map<Integer, LoanRepaymentScheduleInstallment> afterByNumber = new HashMap<>();
        for (final LoanRepaymentScheduleInstallment ci : regularAfter) {
            final BigDecimal principal = nonNull(ci.getPrincipal());
            final BigDecimal interest = nonNull(ci.getInterestCharged());
            if (principal.compareTo(BigDecimal.ZERO) < 0 || interest.compareTo(BigDecimal.ZERO) < 0) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.schedule.regeneration.negative.amount",
                        "Regenerated client repayment schedule contains negative amounts", loan.getId(), ci.getInstallmentNumber());
            }
            actualTotalPrincipal = actualTotalPrincipal.add(principal);
            afterByNumber.put(ci.getInstallmentNumber(), ci);
        }

        if (actualTotalPrincipal.compareTo(expectedTotalPrincipal) != 0) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.schedule.regeneration.principal.mismatch",
                    "Regenerated client repayment schedule failed principal conservation check", expectedTotalPrincipal,
                    actualTotalPrincipal);
        }

        for (final Map.Entry<Integer, RetainedInstallmentSnapshot> entry : retainedSnapshot.entrySet()) {
            final LoanRepaymentScheduleInstallment retained = afterByNumber.get(entry.getKey());
            final RetainedInstallmentSnapshot expected = entry.getValue();
            if (retained == null || !expected.fromDate().equals(retained.getFromDate()) || !expected.dueDate().equals(retained.getDueDate())
                    || expected.principal().compareTo(nonNull(retained.getPrincipal())) != 0
                    || expected.interestCharged().compareTo(nonNull(retained.getInterestCharged())) != 0) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.schedule.regeneration.retained.mutated",
                        "Regenerated client repayment schedule mutated already paid/retained installment", loan.getId(), entry.getKey());
            }
        }
    }

    private record RetainedInstallmentSnapshot(LocalDate fromDate, LocalDate dueDate, BigDecimal principal, BigDecimal interestCharged) {
    }

    private void undoInstallmentPayment(final LoanRediscountObligation obligation, final BigDecimal principalToUndo,
            final BigDecimal interestToUndo) {
        BigDecimal remPrincipal = nonNull(principalToUndo);
        BigDecimal remInterest = nonNull(interestToUndo);

        final List<LoanRediscountInstallment> desc = obligation.getInstallments().stream()
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber).reversed()).toList();

        for (final LoanRediscountInstallment inst : desc) {
            if (remPrincipal.compareTo(BigDecimal.ZERO) <= 0 && remInterest.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            final BigDecimal completedP = nonNull(inst.getPrincipalCompletedDerived());
            final BigDecimal completedI = nonNull(inst.getInterestCompletedDerived());
            final BigDecimal cutP = remPrincipal.min(completedP);
            final BigDecimal cutI = remInterest.min(completedI);
            if (cutP.compareTo(BigDecimal.ZERO) > 0 || cutI.compareTo(BigDecimal.ZERO) > 0) {
                inst.setPrincipalCompletedDerived(completedP.subtract(cutP));
                inst.setInterestCompletedDerived(completedI.subtract(cutI));
                inst.refreshObligationsMet(null);
                remPrincipal = remPrincipal.subtract(cutP);
                remInterest = remInterest.subtract(cutI);
            }
        }
    }

    private void rebuildScheduleFromRemainingTransactions(final LoanRediscountObligation obligation, final Loan loan) {
        final List<LoanRediscountRateHistory> rateHistory = rateHistoryRepository
                .findByLoanIdOrderByEffectiveFromDateAscIdAsc(loan.getId());
        final BigDecimal initialRate = !rateHistory.isEmpty() ? rateHistory.get(0).getFundingAnnualRate()
                : obligation.getCurrentFundingRate();

        final List<LoanRediscountInstallment> rebuilt = scheduleCalculator.buildInitialMirrorInstallmentsFromObligation(loan, obligation,
                initialRate);
        syncInstallmentsInPlace(obligation, rebuilt);
        obligation.recomputeDerivedTotals();

        final List<LoanRediscountTransaction> remainingTxs = obligation.getTransactions().stream()
                .filter(t -> t.isNotReversed() && (t.getTransactionType().isInstallmentPayment() || t.getTransactionType().isPrepayment()))
                .sorted(Comparator.comparing(LoanRediscountTransaction::getTransactionDate).thenComparing(LoanRediscountTransaction::getId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        int rhIdx = 1;
        for (final LoanRediscountTransaction remTx : remainingTxs) {
            while (rhIdx < rateHistory.size() && !rateHistory.get(rhIdx).getEffectiveFromDate().isAfter(remTx.getTransactionDate())) {
                applyRateTrancheToInstallments(obligation, loan, rateHistory.get(rhIdx));
                rhIdx++;
            }
            if (remTx.getTransactionType().isInstallmentPayment()) {
                applyPrincipalAndInterestFifo(obligation.getInstallments(), nonNull(remTx.getPrincipalPortion()),
                        nonNull(remTx.getInterestPortion()), remTx.getTransactionDate());
                obligation.recomputeDerivedTotals();
            } else if (remTx.getTransactionType().isPrepayment()) {
                if (nonNull(remTx.getInterestPortion()).compareTo(BigDecimal.ZERO) > 0) {
                    applyInterestFifo(obligation.getInstallments(), remTx.getInterestPortion(), remTx.getTransactionDate());
                }
                final LoanRediscountPrepaymentStrategy strategy = LoanRediscountPrepaymentStrategy
                        .fromString(remTx.getRecalculationStrategy());
                obligation.setPrincipalOutstanding(obligation.getPrincipalOutstanding().subtract(nonNull(remTx.getPrincipalPortion())));
                scheduleCalculator.recalculateAfterPrepayment(obligation, loan, remTx.getPrincipalPortion(), strategy);
                obligation.recomputeDerivedTotals();
            }
        }

        while (rhIdx < rateHistory.size()) {
            applyRateTrancheToInstallments(obligation, loan, rateHistory.get(rhIdx));
            rhIdx++;
        }
        obligation.recomputeDerivedTotals();
    }

    private void applyRateTrancheToInstallments(final LoanRediscountObligation obligation, final Loan loan,
            final LoanRediscountRateHistory tranche) {
        final List<LoanRediscountInstallment> sorted = obligation.getInstallments().stream()
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();
        final LoanRediscountInstallment target = LoanRediscountScheduleCalculator.findTargetInstallmentForRateChange(sorted, loan,
                tranche.getEffectiveFromDate(), false);
        if (target == null) {
            return;
        }
        scheduleCalculator.recalculateForRateChange(obligation, loan, target.getInstallmentNumber(), tranche.getFundingAnnualRate());
    }

    private void syncInstallmentsInPlace(final LoanRediscountObligation obligation, final List<LoanRediscountInstallment> source) {
        final Map<Integer, LoanRediscountInstallment> existingByNum = new HashMap<>();
        for (final LoanRediscountInstallment inst : obligation.getInstallments()) {
            existingByNum.put(inst.getInstallmentNumber(), inst);
        }
        final Set<Integer> sourceNums = new HashSet<>();
        for (final LoanRediscountInstallment src : source) {
            sourceNums.add(src.getInstallmentNumber());
            final LoanRediscountInstallment target = existingByNum.get(src.getInstallmentNumber());
            if (target != null) {
                target.setFromDate(src.getFromDate());
                target.setDueDate(src.getDueDate());
                target.setPrincipalAmount(src.getPrincipalAmount());
                target.setInterestCharged(src.getInterestCharged());
                target.setFundingAnnualRate(src.getFundingAnnualRate());
                target.resetCompleted();
                target.refreshObligationsMet(null);
            } else {
                src.setObligation(obligation);
                obligation.getInstallments().add(src);
            }
        }
        obligation.getInstallments().removeIf(inst -> !sourceNums.contains(inst.getInstallmentNumber()));
    }

    private List<LoanRediscountInstallment> resolvePaymentCandidates(final LoanRediscountObligation obligation,
            final List<Long> requestedInstallmentIds) {
        if (requestedInstallmentIds == null || requestedInstallmentIds.isEmpty()) {
            return obligation.getInstallments().stream().filter(inst -> !inst.isObligationsMet())
                    .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();
        }
        final Set<Long> idSet = new HashSet<>(requestedInstallmentIds);
        final List<LoanRediscountInstallment> matched = obligation.getInstallments().stream().filter(inst -> idSet.contains(inst.getId()))
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();
        if (matched.size() != idSet.size()) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.installment.not.found",
                    "One or more specified installments do not belong to this obligation");
        }
        for (final LoanRediscountInstallment inst : matched) {
            if (inst.isObligationsMet()) {
                throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.installment.already.paid",
                        "Installment is already paid", inst.getId());
            }
        }
        return matched;
    }

    private void applyInterestFifo(final List<LoanRediscountInstallment> installments, final BigDecimal interestToPay,
            final LocalDate paymentDate) {
        BigDecimal remaining = nonNull(interestToPay);
        final List<LoanRediscountInstallment> sorted = installments.stream().filter(inst -> !inst.isObligationsMet())
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();
        for (final LoanRediscountInstallment inst : sorted) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            final BigDecimal pay = remaining.min(inst.getInterestOutstanding());
            if (pay.compareTo(BigDecimal.ZERO) > 0) {
                inst.applyPayment(BigDecimal.ZERO, pay, paymentDate);
                remaining = remaining.subtract(pay);
            }
        }
    }

    private void applyPrincipalAndInterestFifo(final List<LoanRediscountInstallment> installments, final BigDecimal principalToPay,
            final BigDecimal interestToPay, final LocalDate paymentDate) {
        BigDecimal remP = nonNull(principalToPay);
        BigDecimal remI = nonNull(interestToPay);
        final List<LoanRediscountInstallment> sorted = installments.stream().filter(inst -> !inst.isObligationsMet())
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();
        for (final LoanRediscountInstallment inst : sorted) {
            if (remP.compareTo(BigDecimal.ZERO) <= 0 && remI.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            final BigDecimal payP = remP.min(inst.getPrincipalOutstanding());
            final BigDecimal payI = remI.min(inst.getInterestOutstanding());
            if (payP.compareTo(BigDecimal.ZERO) > 0 || payI.compareTo(BigDecimal.ZERO) > 0) {
                inst.applyPayment(payP, payI, paymentDate);
                remP = remP.subtract(payP);
                remI = remI.subtract(payI);
            }
        }
    }

    private BigDecimal resolveMirrorPrincipal(final Loan loan) {
        final MonetaryCurrency currency = loan.getCurrency();
        final BigDecimal sumInstallments = loan.getRepaymentScheduleInstallments().stream()
                .filter(inst -> !inst.isDownPayment() && !inst.isAdditional()).map(inst -> inst.getPrincipal(currency).getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sumInstallments.compareTo(BigDecimal.ZERO) > 0) {
            return sumInstallments;
        }
        return loan.getPrincipal() != null ? loan.getPrincipal().getAmount() : BigDecimal.ZERO;
    }

    private BigDecimal resolveCurrentClientRate(final Loan loan, final LocalDate targetDate) {
        final List<LoanRediscountRateHistory> history = rateHistoryRepository.findByLoanIdOrderByEffectiveFromDateAscIdAsc(loan.getId());
        LoanRediscountRateHistory matched = null;
        for (final LoanRediscountRateHistory entry : history) {
            if (entry.getEffectiveFromDate() != null && !entry.getEffectiveFromDate().isAfter(targetDate)
                    && (matched == null || !entry.getEffectiveFromDate().isBefore(matched.getEffectiveFromDate()))) {
                matched = entry;
            }
        }
        if (matched != null) {
            return matched.getClientAnnualRate();
        }
        return loan.getLoanRepaymentScheduleDetail().getAnnualNominalInterestRate();
    }

    private LoanRediscountObligation findObligationOrThrow(final Long loanId) {
        return obligationRepository.findByLoanId(loanId)
                .orElseThrow(() -> new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.obligation.not.found",
                        "No rediscount obligation found for loan " + loanId, loanId));
    }

    private void validateTransactionDate(final LoanRediscountObligation obligation, final LocalDate transactionDate) {
        if (transactionDate == null) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.transaction.date.required",
                    "transactionDate is required");
        }
        if (obligation.getActivatedOnDate() != null && transactionDate.isBefore(obligation.getActivatedOnDate())) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.transaction.before.activation",
                    "Transaction date cannot precede rediscount activation date", transactionDate);
        }
    }

    private void validatePermission(final String permissionCode) {
        final AppUser user = context.getAuthenticatedUserIfPresent();
        if (user != null) {
            user.validateHasPermissionTo(permissionCode);
        }
    }

    private Long getCurrentUserIdIfPresent() {
        final AppUser user = context.getAuthenticatedUserIfPresent();
        return user != null ? user.getId() : null;
    }

    private LocalDate currentBusinessDateOrFallback(final LocalDate fallback) {
        final LocalDate businessDate = DateUtils.getBusinessLocalDate();
        return businessDate != null ? businessDate : fallback;
    }

    private LocalDate extractLocalDate(final JsonCommand command, final String paramName, final LocalDate defaultValue) {
        if (command == null || !command.parameterExists(paramName)) {
            return defaultValue;
        }
        if (command.hasParameter("dateFormat") && command.hasParameter("locale")) {
            return command.localDateValueOfParameterNamed(paramName);
        }
        final String raw = command.stringValueOfParameterNamed(paramName);
        return StringUtils.isNotBlank(raw) ? LocalDate.parse(raw.trim()) : defaultValue;
    }

    private BigDecimal extractBigDecimal(final JsonCommand command, final String paramName) {
        if (command == null || !command.parameterExists(paramName)) {
            return null;
        }
        if (command.hasParameter("locale")) {
            return command.bigDecimalValueOfParameterNamed(paramName);
        }
        final JsonElement parsed = command.parsedJson();
        if (parsed != null && parsed.isJsonObject()) {
            return fromApiJsonHelper.extractBigDecimalNamed(paramName, parsed, Locale.US);
        }
        return null;
    }

    private Boolean extractBoolean(final JsonCommand command, final String paramName, final Boolean defaultValue) {
        if (command == null || !command.parameterExists(paramName)) {
            return defaultValue;
        }
        final Boolean value = command.booleanObjectValueOfParameterNamed(paramName);
        return value != null ? value : defaultValue;
    }

    private Long extractLong(final JsonCommand command, final String paramName) {
        if (command == null || !command.parameterExists(paramName)) {
            return null;
        }
        return command.longValueOfParameterNamed(paramName);
    }

    private String extractString(final JsonCommand command, final String paramName) {
        if (command == null || !command.parameterExists(paramName)) {
            return null;
        }
        return command.stringValueOfParameterNamed(paramName);
    }

    private List<Long> extractLongList(final JsonCommand command, final String paramName) {
        final List<Long> result = new ArrayList<>();
        if (command == null || !command.parameterExists(paramName)) {
            return result;
        }
        final JsonElement parsed = command.parsedJson();
        if (parsed == null || !parsed.isJsonObject()) {
            return result;
        }
        final JsonObject obj = parsed.getAsJsonObject();
        if (!obj.has(paramName) || obj.get(paramName).isJsonNull() || !obj.get(paramName).isJsonArray()) {
            return result;
        }
        final JsonArray array = obj.getAsJsonArray(paramName);
        for (final JsonElement elem : array) {
            if (elem != null && !elem.isJsonNull()) {
                result.add(elem.getAsLong());
            }
        }
        return result;
    }

    private static BigDecimal nonNull(final BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
