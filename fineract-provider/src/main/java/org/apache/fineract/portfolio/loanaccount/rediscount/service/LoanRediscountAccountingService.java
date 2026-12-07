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
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.common.AccountingConstants.CashAccountsForLoan;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.accounting.journalentry.domain.JournalEntry;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryRepository;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryType;
import org.apache.fineract.accounting.journalentry.service.AccountingProcessorHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.PortfolioProductType;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransaction;
import org.apache.fineract.portfolio.paymentdetail.domain.PaymentDetail;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LoanRediscountAccountingService {

    public static final String REDISCOUNT_TX_PREFIX = "RD";
    public static final String REDISCOUNT_REVERSAL_TX_PREFIX = "RDR";

    private final AccountingProcessorHelper accountingProcessorHelper;
    private final JournalEntryRepository journalEntryRepository;

    public String postActivationEntries(final Loan loan, final LoanRediscountTransaction tx, final PaymentDetail paymentDetail) {
        if (isAccountingDisabled(loan) || tx == null || !isPositive(tx.getAmount())) {
            return null;
        }
        final Office office = loan.getOffice();
        checkBranchClosure(office, tx.getTransactionDate());

        final Long loanProductId = loan.getLoanProduct().getId();
        final Long paymentTypeId = paymentDetail != null && paymentDetail.getPaymentType() != null ? paymentDetail.getPaymentType().getId()
                : null;
        final String journalTxId = REDISCOUNT_TX_PREFIX + tx.getId();
        final String currencyCode = loan.getCurrencyCode();
        final BigDecimal amount = tx.getAmount();

        final GLAccount fundSourceAccount = accountingProcessorHelper.getLinkedGLAccountForLoanProduct(loanProductId,
                CashAccountsForLoan.FUND_SOURCE.getValue(), paymentTypeId);
        final GLAccount rediscountLiabilityAccount = accountingProcessorHelper.getLinkedGLAccountForLoanProduct(loanProductId,
                CashAccountsForLoan.REDISCOUNT_LIABILITY.getValue(), paymentTypeId);

        saveJournalEntry(office, paymentDetail, fundSourceAccount, currencyCode, journalTxId, tx.getTransactionDate(),
                JournalEntryType.DEBIT, amount, tx.getNote(), loan.getId(), tx.getBatchReference());
        saveJournalEntry(office, paymentDetail, rediscountLiabilityAccount, currencyCode, journalTxId, tx.getTransactionDate(),
                JournalEntryType.CREDIT, amount, tx.getNote(), loan.getId(), tx.getBatchReference());
        return journalTxId;
    }

    public String postPaymentEntries(final Loan loan, final LoanRediscountTransaction tx, final PaymentDetail paymentDetail) {
        if (isAccountingDisabled(loan) || tx == null || !isPositive(tx.getAmount())) {
            return null;
        }
        final BigDecimal principalPortion = nonNull(tx.getPrincipalPortion());
        final BigDecimal interestPortion = nonNull(tx.getInterestPortion());
        final BigDecimal totalAmount = principalPortion.add(interestPortion);
        if (!isPositive(totalAmount)) {
            return null;
        }

        final Office office = loan.getOffice();
        checkBranchClosure(office, tx.getTransactionDate());

        final Long loanProductId = loan.getLoanProduct().getId();
        final Long paymentTypeId = paymentDetail != null && paymentDetail.getPaymentType() != null ? paymentDetail.getPaymentType().getId()
                : null;
        final String journalTxId = REDISCOUNT_TX_PREFIX + tx.getId();
        final String currencyCode = loan.getCurrencyCode();

        if (isPositive(principalPortion)) {
            final GLAccount rediscountLiabilityAccount = accountingProcessorHelper.getLinkedGLAccountForLoanProduct(loanProductId,
                    CashAccountsForLoan.REDISCOUNT_LIABILITY.getValue(), paymentTypeId);
            saveJournalEntry(office, paymentDetail, rediscountLiabilityAccount, currencyCode, journalTxId, tx.getTransactionDate(),
                    JournalEntryType.DEBIT, principalPortion, tx.getNote(), loan.getId(), tx.getBatchReference());
        }

        if (isPositive(interestPortion)) {
            final GLAccount rediscountInterestExpenseAccount = accountingProcessorHelper.getLinkedGLAccountForLoanProduct(loanProductId,
                    CashAccountsForLoan.REDISCOUNT_INTEREST_EXPENSE.getValue(), paymentTypeId);
            saveJournalEntry(office, paymentDetail, rediscountInterestExpenseAccount, currencyCode, journalTxId, tx.getTransactionDate(),
                    JournalEntryType.DEBIT, interestPortion, tx.getNote(), loan.getId(), tx.getBatchReference());
        }

        final GLAccount fundSourceAccount = accountingProcessorHelper.getLinkedGLAccountForLoanProduct(loanProductId,
                CashAccountsForLoan.FUND_SOURCE.getValue(), paymentTypeId);
        saveJournalEntry(office, paymentDetail, fundSourceAccount, currencyCode, journalTxId, tx.getTransactionDate(),
                JournalEntryType.CREDIT, totalAmount, tx.getNote(), loan.getId(), tx.getBatchReference());
        return journalTxId;
    }

    public void reverseJournalEntries(final Loan loan, final LoanRediscountTransaction tx, final LocalDate reversalDate) {
        if (isAccountingDisabled(loan) || tx == null || StringUtils.isBlank(tx.getJournalTransactionId())) {
            return;
        }
        final List<JournalEntry> entries = journalEntryRepository.findJournalEntries(tx.getJournalTransactionId(),
                PortfolioProductType.LOAN.getValue());
        if (entries.isEmpty()) {
            return;
        }

        checkBranchClosure(loan.getOffice(), reversalDate);
        final String reversalTxId = REDISCOUNT_REVERSAL_TX_PREFIX + tx.getId();

        for (final JournalEntry original : entries) {
            final JournalEntryType invertedType = original.isDebitEntry() ? JournalEntryType.CREDIT : JournalEntryType.DEBIT;
            final JournalEntry reversal = JournalEntry.createNew(original.getOffice(), original.getPaymentDetail(), original.getGlAccount(),
                    original.getCurrencyCode(), reversalTxId, false, reversalDate, invertedType, original.getAmount(),
                    original.getDescription(), original.getEntityType(), original.getEntityId(), original.getReferenceNumber(), null, null,
                    null, null);
            reversal.setReversed(true);
            journalEntryRepository.saveAndFlush(reversal);
            original.setReversed(true);
            original.setReversalJournalEntry(reversal);
            journalEntryRepository.saveAndFlush(original);
        }
    }

    private void saveJournalEntry(final Office office, final PaymentDetail paymentDetail, final GLAccount glAccount,
            final String currencyCode, final String transactionId, final LocalDate transactionDate, final JournalEntryType type,
            final BigDecimal amount, final String note, final Long loanId, final String referenceNumber) {
        final JournalEntry entry = JournalEntry.createNew(office, paymentDetail, glAccount, currencyCode, transactionId, false,
                transactionDate, type, amount, note, PortfolioProductType.LOAN.getValue(), loanId, referenceNumber, null, null, null, null);
        journalEntryRepository.saveAndFlush(entry);
    }

    private void checkBranchClosure(final Office office, final LocalDate transactionDate) {
        if (office != null && office.getId() != null) {
            final GLClosure latestClosure = accountingProcessorHelper.getLatestClosureByBranch(office.getId());
            accountingProcessorHelper.checkForBranchClosures(latestClosure, transactionDate);
        }
    }

    private boolean isAccountingDisabled(final Loan loan) {
        return loan == null || loan.getLoanProduct() == null || loan.getLoanProduct().isAccountingDisabled();
    }

    private static boolean isPositive(final BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) > 0;
    }

    private static BigDecimal nonNull(final BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
