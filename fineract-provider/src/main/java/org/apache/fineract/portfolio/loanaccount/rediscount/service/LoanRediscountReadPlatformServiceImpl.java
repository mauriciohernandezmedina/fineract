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
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.LoanRediscountData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.LoanRediscountInstallmentData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.LoanRediscountRateHistoryData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.LoanRediscountTransactionData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountDueInstallmentData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountRateChangePreviewData;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationStatus;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransaction;
import org.apache.fineract.portfolio.paymenttype.data.PaymentTypeData;
import org.apache.fineract.portfolio.paymenttype.service.PaymentTypeReadService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LoanRediscountReadPlatformServiceImpl implements LoanRediscountReadPlatformService {

    private static final String RESOURCE_NAME = "LOANREDISCOUNT";

    private final PlatformSecurityContext context;
    private final LoanRepositoryWrapper loanRepositoryWrapper;
    private final LoanRediscountObligationRepository obligationRepository;
    private final LoanRediscountRateHistoryRepository rateHistoryRepository;
    private final PaymentTypeReadService paymentTypeReadService;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public LoanRediscountData retrieveOneByLoanId(final Long loanId) {
        validateReadPermission();

        final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId);
        final LoanRediscountObligation obligation = obligationRepository.findByLoanId(loanId).orElse(null);
        final List<LoanRediscountRateHistory> historyList = rateHistoryRepository.findByLoanIdOrderByEffectiveFromDateAscIdAsc(loanId);
        final List<PaymentTypeData> paymentTypeOptions = paymentTypeReadService.retrieveAllPaymentTypes();

        final List<LoanRediscountRateHistoryData> historyData = historyList.stream().map(this::toRateHistoryData).toList();
        final BigDecimal currentClientRate = resolveCurrentClientRate(loan, historyList);

        if (obligation == null) {
            final BigDecimal fundingRate = loan.getRediscountFundingRate();
            final BigDecimal margin = currentClientRate != null && fundingRate != null ? currentClientRate.subtract(fundingRate)
                    : BigDecimal.ZERO;
            return new LoanRediscountData(loan.getId(), loan.getAccountNumber(), loan.loanProduct().getId(), loan.loanProduct().getName(),
                    loan.getCurrencyCode(), loan.isRediscounted(), false, null, loan.getFund() != null ? loan.getFund().getId() : null,
                    loan.getFund() != null ? loan.getFund().getName() : null, null, null, null, null, null, null, null, null, null, null,
                    fundingRate, currentClientRate, margin, null, List.of(), List.of(), historyData, paymentTypeOptions);
        }

        final List<LoanRediscountInstallmentData> installments = obligation.getInstallments().stream()
                .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).map(this::toInstallmentData).toList();

        final List<LoanRediscountTransactionData> transactions = obligation
                .getTransactions().stream().sorted(Comparator.comparing(LoanRediscountTransaction::getTransactionDate)
                        .thenComparing(LoanRediscountTransaction::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(this::toTransactionData).toList();

        final BigDecimal currentMargin = currentClientRate != null && obligation.getCurrentFundingRate() != null
                ? currentClientRate.subtract(obligation.getCurrentFundingRate())
                : BigDecimal.ZERO;

        return new LoanRediscountData(loan.getId(), loan.getAccountNumber(), loan.loanProduct().getId(), loan.loanProduct().getName(),
                loan.getCurrencyCode(), loan.isRediscounted(), true, obligation.getId(),
                obligation.getFund() != null ? obligation.getFund().getId() : null,
                obligation.getFund() != null ? obligation.getFund().getName() : null, obligation.getStatusEnum(),
                obligation.getStatus().getCode(), obligation.getActivationMode().name(), obligation.getActivatedOnDate(),
                obligation.getPrincipalAmount(), obligation.getPrincipalPaid(), obligation.getPrincipalOutstanding(),
                obligation.getInterestCharged(), obligation.getInterestPaid(), obligation.getInterestOutstanding(),
                obligation.getCurrentFundingRate(), currentClientRate, currentMargin, obligation.getActivationJournalTxId(), installments,
                transactions, historyData, paymentTypeOptions);
    }

    @Override
    public List<RediscountDueInstallmentData> retrieveDueInstallments(final Long fundId, final Long productId, final LocalDate fromDate,
            final LocalDate toDate, final boolean includeOverdue) {
        validateReadPermission();

        final StringBuilder sql = new StringBuilder("""
                SELECT i.id AS installment_id,
                       o.id AS obligation_id,
                       l.id AS loan_id,
                       l.account_no AS loan_account_no,
                       lp.id AS product_id,
                       lp.name AS product_name,
                       o.fund_id AS fund_id,
                       f.name AS fund_name,
                       l.client_id AS client_id,
                       COALESCE(c.display_name, g.display_name) AS client_name,
                       l.currency_code AS currency_code,
                       i.installment_number,
                       i.from_date,
                       i.due_date,
                       i.principal_amount,
                       i.principal_completed_derived,
                       (i.principal_amount - i.principal_completed_derived) AS principal_outstanding,
                       i.interest_charged,
                       i.interest_completed_derived,
                       (i.interest_charged - i.interest_completed_derived) AS interest_outstanding,
                       i.funding_annual_rate
                FROM m_loan_rediscount_installment i
                JOIN m_loan_rediscount_obligation o ON o.id = i.obligation_id
                JOIN m_loan l ON l.id = o.loan_id
                JOIN m_product_loan lp ON lp.id = l.product_id
                LEFT JOIN m_fund f ON f.id = o.fund_id
                LEFT JOIN m_client c ON c.id = l.client_id
                LEFT JOIN m_group g ON g.id = l.group_id
                WHERE o.status_enum = ?
                  AND i.obligations_met = FALSE
                """);

        final List<Object> params = new ArrayList<>();
        params.add(LoanRediscountObligationStatus.ACTIVE.getValue());

        if (fundId != null) {
            sql.append(" AND o.fund_id = ?");
            params.add(fundId);
        }
        if (productId != null) {
            sql.append(" AND l.product_id = ?");
            params.add(productId);
        }
        if (includeOverdue) {
            if (toDate != null) {
                sql.append(" AND i.due_date <= ?");
                params.add(Date.valueOf(toDate));
            }
        } else {
            if (fromDate != null) {
                sql.append(" AND i.due_date >= ?");
                params.add(Date.valueOf(fromDate));
            }
            if (toDate != null) {
                sql.append(" AND i.due_date <= ?");
                params.add(Date.valueOf(toDate));
            }
        }

        sql.append(" ORDER BY i.due_date ASC, l.id ASC, i.installment_number ASC");

        final LocalDate businessDate = DateUtils.getBusinessLocalDate() != null ? DateUtils.getBusinessLocalDate() : LocalDate.now();

        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> {
            final LocalDate dueDate = rs.getDate("due_date").toLocalDate();
            final BigDecimal principalOutstanding = rs.getBigDecimal("principal_outstanding").max(BigDecimal.ZERO);
            final BigDecimal interestOutstanding = rs.getBigDecimal("interest_outstanding").max(BigDecimal.ZERO);
            final BigDecimal totalOutstanding = principalOutstanding.add(interestOutstanding);
            final Long clientIdObj = rs.getObject("client_id") != null ? rs.getLong("client_id") : null;
            final Long fundIdObj = rs.getObject("fund_id") != null ? rs.getLong("fund_id") : null;
            return new RediscountDueInstallmentData(rs.getLong("installment_id"), rs.getLong("obligation_id"), rs.getLong("loan_id"),
                    rs.getString("loan_account_no"), rs.getLong("product_id"), rs.getString("product_name"), fundIdObj,
                    rs.getString("fund_name"), clientIdObj, rs.getString("client_name"), rs.getString("currency_code"),
                    rs.getInt("installment_number"), rs.getDate("from_date").toLocalDate(), dueDate, rs.getBigDecimal("principal_amount"),
                    rs.getBigDecimal("principal_completed_derived"), principalOutstanding, rs.getBigDecimal("interest_charged"),
                    rs.getBigDecimal("interest_completed_derived"), interestOutstanding, totalOutstanding,
                    rs.getBigDecimal("funding_annual_rate"), dueDate.isBefore(businessDate));
        }, params.toArray());
    }

    @Override
    public List<RediscountRateChangePreviewData> previewRateChange(final Long fundId, final Long productId,
            final LocalDate effectiveFromDate, final BigDecimal newFundingAnnualRate, final boolean passToClient) {
        validateReadPermission();

        final List<LoanRediscountObligation> obligations = obligationRepository.findFiltered(fundId, productId,
                List.of(LoanRediscountObligationStatus.PENDING_ACTIVATION.getValue(), LoanRediscountObligationStatus.ACTIVE.getValue()));

        final List<RediscountRateChangePreviewData> previews = new ArrayList<>(obligations.size());
        for (final LoanRediscountObligation obligation : obligations) {
            final Loan loan = obligation.getLoan();
            final List<LoanRediscountRateHistory> historyList = rateHistoryRepository
                    .findByLoanIdOrderByEffectiveFromDateAscIdAsc(loan.getId());
            final BigDecimal currentClientRate = resolveCurrentClientRate(loan, historyList);
            final BigDecimal currentFundingRate = obligation.getCurrentFundingRate();
            final BigDecimal currentMargin = currentClientRate.subtract(currentFundingRate);

            final List<LoanRediscountInstallment> sorted = obligation.getInstallments().stream()
                    .sorted(Comparator.comparing(LoanRediscountInstallment::getInstallmentNumber)).toList();

            final LoanRediscountInstallment target = (passToClient && loan.isProgressiveSchedule()) ? null
                    : LoanRediscountScheduleCalculator.findTargetInstallmentForRateChange(sorted, loan, effectiveFromDate, passToClient);

            final Integer targetInstallmentNumber = target != null ? target.getInstallmentNumber() : null;
            final int affectedCount = targetInstallmentNumber == null ? 0
                    : (int) sorted.stream().filter(i -> !i.isObligationsMet() && i.getInstallmentNumber() >= targetInstallmentNumber)
                            .count();

            final BigDecimal projectedClientRate = passToClient && newFundingAnnualRate != null ? newFundingAnnualRate.add(currentMargin)
                    : currentClientRate;

            boolean eligible = target != null && newFundingAnnualRate != null && newFundingAnnualRate.compareTo(BigDecimal.ZERO) > 0;
            String ineligibleReason = null;
            if (newFundingAnnualRate == null || newFundingAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
                ineligibleReason = "error.msg.loan.rediscount.funding.rate.must.be.positive";
                eligible = false;
            } else if (currentFundingRate != null && newFundingAnnualRate.compareTo(currentFundingRate) == 0) {
                ineligibleReason = "error.msg.loan.rediscount.rate.unchanged";
                eligible = false;
            } else if (passToClient && loan.isProgressiveSchedule()) {
                ineligibleReason = "error.msg.loan.rediscount.progressive.rate.change.not.supported";
                eligible = false;
            } else if (target == null) {
                ineligibleReason = "error.msg.loan.rediscount.no.eligible.installment.for.rate.change";
                eligible = false;
            } else if (!passToClient && newFundingAnnualRate.compareTo(currentClientRate) > 0) {
                ineligibleReason = "error.msg.loan.rediscount.funding.rate.exceeds.client.rate";
                eligible = false;
            } else if (passToClient
                    && (projectedClientRate.compareTo(BigDecimal.ZERO) <= 0 || newFundingAnnualRate.compareTo(projectedClientRate) > 0)) {
                ineligibleReason = "error.msg.loan.rediscount.invalid.client.rate";
                eligible = false;
            }

            final String clientName = loan.getClient() != null ? loan.getClient().getDisplayName()
                    : (loan.getGroup() != null ? loan.getGroup().getName() : null);

            previews.add(new RediscountRateChangePreviewData(obligation.getId(), loan.getId(), loan.getAccountNumber(),
                    loan.loanProduct().getId(), loan.loanProduct().getName(),
                    obligation.getFund() != null ? obligation.getFund().getId() : null,
                    obligation.getFund() != null ? obligation.getFund().getName() : null, clientName, currentFundingRate, currentClientRate,
                    newFundingAnnualRate, projectedClientRate, passToClient, target != null ? target.getInstallmentNumber() : null,
                    target != null ? target.getFromDate() : null, affectedCount, eligible, ineligibleReason));
        }
        return previews;
    }

    @Override
    public List<RediscountRateChangePreviewData> previewClientRateChange(final Long fundId, final Long productId, final Long clientTypeId,
            final LocalDate effectiveFromDate, final BigDecimal newClientAnnualRate) {
        validateReadPermission();

        final List<LoanRediscountObligation> obligations = obligationRepository.findFilteredWithClientType(fundId, productId, clientTypeId,
                List.of(LoanRediscountObligationStatus.PENDING_ACTIVATION.getValue(), LoanRediscountObligationStatus.ACTIVE.getValue()));

        final List<RediscountRateChangePreviewData> previews = new ArrayList<>(obligations.size());
        for (final LoanRediscountObligation obligation : obligations) {
            final Loan loan = obligation.getLoan();
            final List<LoanRediscountRateHistory> historyList = rateHistoryRepository
                    .findByLoanIdOrderByEffectiveFromDateAscIdAsc(loan.getId());
            final BigDecimal currentClientRate = resolveCurrentClientRate(loan, historyList);
            final BigDecimal currentFundingRate = obligation.getCurrentFundingRate();

            final LoanRepaymentScheduleInstallment target = loan.isProgressiveSchedule() ? null
                    : LoanRediscountScheduleCalculator.findTargetClientInstallmentForRateChange(loan, effectiveFromDate);

            final Integer targetInstallmentNumber = target != null ? target.getInstallmentNumber() : null;
            final int affectedCount = targetInstallmentNumber == null ? 0
                    : (int) loan.getRepaymentScheduleInstallments().stream()
                            .filter(ci -> !ci.isDownPayment() && !ci.isAdditional() && ci.getInstallmentNumber() >= targetInstallmentNumber)
                            .count();

            boolean eligible = target != null && newClientAnnualRate != null && newClientAnnualRate.compareTo(BigDecimal.ZERO) > 0;
            String ineligibleReason = null;
            if (newClientAnnualRate == null || newClientAnnualRate.compareTo(BigDecimal.ZERO) <= 0) {
                ineligibleReason = "error.msg.loan.rediscount.client.rate.must.be.positive";
                eligible = false;
            } else if (loan.isProgressiveSchedule()) {
                ineligibleReason = "error.msg.loan.rediscount.progressive.rate.change.not.supported";
                eligible = false;
            } else if (currentFundingRate != null && newClientAnnualRate.compareTo(currentFundingRate) < 0) {
                ineligibleReason = "error.msg.loan.rediscount.client.rate.below.funding.rate";
                eligible = false;
            } else if (currentClientRate != null && newClientAnnualRate.compareTo(currentClientRate) == 0) {
                ineligibleReason = "error.msg.loan.rediscount.client.rate.unchanged";
                eligible = false;
            } else if (target == null) {
                ineligibleReason = "error.msg.loan.rediscount.no.eligible.installment.for.rate.change";
                eligible = false;
            }

            final String clientName = loan.getClient() != null ? loan.getClient().getDisplayName()
                    : (loan.getGroup() != null ? loan.getGroup().getName() : null);

            previews.add(new RediscountRateChangePreviewData(obligation.getId(), loan.getId(), loan.getAccountNumber(),
                    loan.loanProduct().getId(), loan.loanProduct().getName(),
                    obligation.getFund() != null ? obligation.getFund().getId() : null,
                    obligation.getFund() != null ? obligation.getFund().getName() : null, clientName, currentFundingRate, currentClientRate,
                    currentFundingRate, newClientAnnualRate, true, targetInstallmentNumber, target != null ? target.getFromDate() : null,
                    affectedCount, eligible, ineligibleReason));
        }
        return previews;
    }

    private LoanRediscountInstallmentData toInstallmentData(final LoanRediscountInstallment inst) {
        return new LoanRediscountInstallmentData(inst.getId(), inst.getObligation().getId(), inst.getInstallmentNumber(),
                inst.getFromDate(), inst.getDueDate(), inst.getPrincipalAmount(), inst.getPrincipalCompletedDerived(),
                inst.getPrincipalOutstanding(), inst.getInterestCharged(), inst.getInterestCompletedDerived(),
                inst.getInterestOutstanding(), inst.getTotalDue(), inst.getTotalOutstanding(), inst.getFundingAnnualRate(),
                inst.isObligationsMet(), inst.getObligationsMetOnDate());
    }

    private LoanRediscountTransactionData toTransactionData(final LoanRediscountTransaction tx) {
        final Long paymentTypeId = tx.getPaymentDetail() != null && tx.getPaymentDetail().getPaymentType() != null
                ? tx.getPaymentDetail().getPaymentType().getId()
                : null;
        final String paymentTypeName = tx.getPaymentDetail() != null && tx.getPaymentDetail().getPaymentType() != null
                ? tx.getPaymentDetail().getPaymentType().getName()
                : null;
        return new LoanRediscountTransactionData(tx.getId(), tx.getObligation().getId(), tx.getTransactionTypeEnum(),
                tx.getTransactionType().getCode(), tx.getTransactionDate(), tx.getAmount(), tx.getPrincipalPortion(),
                tx.getInterestPortion(), tx.getOutstandingLoanBalanceDerived(), paymentTypeId, paymentTypeName,
                tx.getJournalTransactionId(), tx.getBatchReference(), tx.getRecalculationStrategy(), tx.isReversed(), tx.getNote(),
                tx.getCreatedOnUtc());
    }

    private LoanRediscountRateHistoryData toRateHistoryData(final LoanRediscountRateHistory rh) {
        final BigDecimal margin = rh.getClientAnnualRate() != null && rh.getFundingAnnualRate() != null
                ? rh.getClientAnnualRate().subtract(rh.getFundingAnnualRate())
                : BigDecimal.ZERO;
        return new LoanRediscountRateHistoryData(rh.getId(), rh.getLoanId(), rh.getEffectiveFromDate(), rh.getFundingAnnualRate(),
                rh.getClientAnnualRate(), margin, rh.isPassToClient(), rh.getCreatedBy(), rh.getCreatedOnUtc());
    }

    private BigDecimal resolveCurrentClientRate(final Loan loan, final List<LoanRediscountRateHistory> historyList) {
        if (historyList != null && !historyList.isEmpty()) {
            return historyList.get(historyList.size() - 1).getClientAnnualRate();
        }
        return loan.getLoanRepaymentScheduleDetail() != null ? loan.getLoanRepaymentScheduleDetail().getAnnualNominalInterestRate()
                : BigDecimal.ZERO;
    }

    private void validateReadPermission() {
        final AppUser user = context.getAuthenticatedUserIfPresent();
        if (user != null) {
            user.validateHasReadPermission(RESOURCE_NAME);
        }
    }
}
