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
package org.apache.fineract.portfolio.loanaccount.rediscount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.common.AccountingConstants.CashAccountsForLoan;
import org.apache.fineract.accounting.journalentry.data.ChargePaymentDTO;
import org.apache.fineract.accounting.journalentry.data.LoanDTO;
import org.apache.fineract.accounting.journalentry.data.LoanTransactionDTO;
import org.apache.fineract.accounting.journalentry.service.AccountingProcessorHelper;
import org.apache.fineract.accounting.journalentry.service.CashBasedAccountingProcessorForLoan;
import org.apache.fineract.accounting.journalentry.service.JournalEntryWritePlatformService;
import org.apache.fineract.accounting.journalentry.service.LoanCommonAccountingHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.loanaccount.data.LoanTransactionEnumData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CashBasedRediscountAccountingTest {

    private static final Long LOAN_ID = 42L;
    private static final Long LOAN_PRODUCT_ID = 7L;
    private static final Long OFFICE_ID = 1L;
    private static final Long PAYMENT_TYPE_ID = 3L;
    private static final String CURRENCY_CODE = "USD";
    private static final LocalDate TXN_DATE = LocalDate.of(2026, 6, 15);

    private record RecordedEntry(boolean debit, int accountType, BigDecimal amount) {
    }

    @Mock
    private AccountingProcessorHelper helper;

    @Mock
    private JournalEntryWritePlatformService journalEntryWritePlatformService;

    private CashBasedAccountingProcessorForLoan processor;
    private List<RecordedEntry> recordedEntries;

    @BeforeEach
    void setUp() {
        processor = new CashBasedAccountingProcessorForLoan(helper, journalEntryWritePlatformService,
                new LoanCommonAccountingHelper(helper));
        recordedEntries = new ArrayList<>();

        Office office = Office.headOffice("Main Office", TXN_DATE, null);
        when(helper.getOfficeById(OFFICE_ID)).thenReturn(office);
        when(helper.getLatestClosureByBranch(OFFICE_ID)).thenReturn(mock(GLClosure.class));

        lenient().doAnswer(invocation -> {
            int accountType = invocation.getArgument(2);
            BigDecimal amount = invocation.getArgument(8);
            recordedEntries.add(new RecordedEntry(true, accountType, amount));
            return null;
        }).when(helper).createDebitJournalEntryForLoan(any(Office.class), anyString(), anyInt(), anyLong(), any(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class));

        lenient().doAnswer(invocation -> {
            int accountType = invocation.getArgument(2);
            BigDecimal amount = invocation.getArgument(8);
            recordedEntries.add(new RecordedEntry(false, accountType, amount));
            return null;
        }).when(helper).createCreditJournalEntryForLoan(any(Office.class), anyString(), anyInt(), anyLong(), any(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class));

        lenient().doAnswer(invocation -> {
            CashAccountsForLoan accountType = invocation.getArgument(2);
            BigDecimal amount = invocation.getArgument(8);
            recordedEntries.add(new RecordedEntry(false, accountType.getValue(), amount));
            return null;
        }).when(helper).createCreditJournalEntryForLoan(any(Office.class), anyString(), any(CashAccountsForLoan.class), anyLong(), any(),
                anyLong(), anyString(), any(LocalDate.class), any(BigDecimal.class));

        lenient().doAnswer(invocation -> {
            int accountType = invocation.getArgument(2);
            BigDecimal amount = invocation.getArgument(7);
            recordedEntries.add(new RecordedEntry(false, accountType, amount));
            return null;
        }).when(helper).createCreditJournalEntryForLoanCharges(any(Office.class), anyString(), anyInt(), anyLong(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class), anyList());

        lenient().doAnswer(invocation -> {
            int accountType = invocation.getArgument(2);
            BigDecimal amount = invocation.getArgument(7);
            recordedEntries.add(new RecordedEntry(true, accountType, amount));
            return null;
        }).when(helper).createDebitJournalEntryForLoanCharges(any(Office.class), anyString(), anyInt(), anyLong(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class), anyList());
    }

    @Test
    void shouldCreditRediscountLiabilityOnSimultaneousDisbursementAndSatisfyDoubleEntry() {
        LoanTransactionEnumData disbType = mock(LoanTransactionEnumData.class);
        when(disbType.isDisbursement()).thenReturn(true);

        LoanTransactionDTO disbTxn = new LoanTransactionDTO(OFFICE_ID, PAYMENT_TYPE_ID, "L200", TXN_DATE, disbType,
                new BigDecimal("5000.00"), new BigDecimal("5000.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                false, Collections.emptyList(), Collections.emptyList(), false, null, null, null, null, null);
        disbTxn.setRediscountSimultaneousDisbursement(true);

        processor.createJournalEntriesForLoan(buildLoanDTO(disbTxn));

        assertDoubleEntryBalanced();
        assertHasEntry(true, CashAccountsForLoan.LOAN_PORTFOLIO.getValue(), "5000.00");
        assertHasEntry(false, CashAccountsForLoan.REDISCOUNT_LIABILITY.getValue(), "5000.00");
        assertNoEntryForAccount(CashAccountsForLoan.FUND_SOURCE.getValue());
    }

    @Test
    void shouldCreditFundSourceOnPostDisbursementModeAndSatisfyDoubleEntry() {
        LoanTransactionEnumData disbType = mock(LoanTransactionEnumData.class);
        when(disbType.isDisbursement()).thenReturn(true);

        LoanTransactionDTO disbTxn = new LoanTransactionDTO(OFFICE_ID, PAYMENT_TYPE_ID, "L201", TXN_DATE, disbType,
                new BigDecimal("5000.00"), new BigDecimal("5000.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                false, Collections.emptyList(), Collections.emptyList(), false, null, null, null, null, null);
        disbTxn.setRediscountSimultaneousDisbursement(false);

        processor.createJournalEntriesForLoan(buildLoanDTO(disbTxn));

        assertDoubleEntryBalanced();
        assertHasEntry(true, CashAccountsForLoan.LOAN_PORTFOLIO.getValue(), "5000.00");
        assertHasEntry(false, CashAccountsForLoan.FUND_SOURCE.getValue(), "5000.00");
        assertNoEntryForAccount(CashAccountsForLoan.REDISCOUNT_LIABILITY.getValue());
    }

    @Test
    void shouldSplitInterestAndKeepFeesAndPenalties100PercentInstitutionalOnMixedRepayment() {
        LoanTransactionEnumData repayType = mock(LoanTransactionEnumData.class);
        when(repayType.isRepaymentType()).thenReturn(true);
        when(repayType.isChargeAdjustment()).thenReturn(false);

        List<ChargePaymentDTO> feePayments = List.of(new ChargePaymentDTO(1L, new BigDecimal("15.00"), 101L));
        List<ChargePaymentDTO> penaltyPayments = List.of(new ChargePaymentDTO(2L, new BigDecimal("12.00"), 102L));

        LoanTransactionDTO repayTxn = new LoanTransactionDTO(OFFICE_ID, PAYMENT_TYPE_ID, "L202", TXN_DATE, repayType,
                new BigDecimal("322.00"), new BigDecimal("200.00"), new BigDecimal("95.00"), new BigDecimal("15.00"),
                new BigDecimal("12.00"), BigDecimal.ZERO, false, penaltyPayments, feePayments, false, null, null, null, null, null);
        repayTxn.setRediscountFundedInterest(new BigDecimal("70.00"));
        repayTxn.setRediscountIntermediationInterest(new BigDecimal("25.00"));

        processor.createJournalEntriesForLoan(buildLoanDTO(repayTxn));

        assertDoubleEntryBalanced();
        assertHasEntry(true, CashAccountsForLoan.FUND_SOURCE.getValue(), "322.00");
        assertHasEntry(false, CashAccountsForLoan.LOAN_PORTFOLIO.getValue(), "200.00");
        assertHasEntry(false, CashAccountsForLoan.INTEREST_ON_LOANS.getValue(), "70.00");
        assertHasEntry(false, CashAccountsForLoan.REDISCOUNT_INTERMEDIATION_INCOME.getValue(), "25.00");
        assertHasEntry(false, CashAccountsForLoan.INCOME_FROM_FEES.getValue(), "15.00");
        assertHasEntry(false, CashAccountsForLoan.INCOME_FROM_PENALTIES.getValue(), "12.00");
    }

    @Test
    void shouldNotCreateZeroAmountJournalEntryOnZeroMarginBoundary() {
        LoanTransactionEnumData repayType = mock(LoanTransactionEnumData.class);
        when(repayType.isRepaymentType()).thenReturn(true);
        when(repayType.isChargeAdjustment()).thenReturn(false);

        LoanTransactionDTO repayTxn = new LoanTransactionDTO(OFFICE_ID, PAYMENT_TYPE_ID, "L203", TXN_DATE, repayType,
                new BigDecimal("170.00"), new BigDecimal("100.00"), new BigDecimal("70.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, false, Collections.emptyList(), Collections.emptyList(), false, null, null, null, null, null);
        repayTxn.setRediscountFundedInterest(new BigDecimal("70.00"));
        repayTxn.setRediscountIntermediationInterest(new BigDecimal("0.00"));

        processor.createJournalEntriesForLoan(buildLoanDTO(repayTxn));

        assertDoubleEntryBalanced();
        assertNoZeroAmountEntries();
        assertHasEntry(false, CashAccountsForLoan.INTEREST_ON_LOANS.getValue(), "70.00");
        assertNoEntryForAccount(CashAccountsForLoan.REDISCOUNT_INTERMEDIATION_INCOME.getValue());
    }

    @Test
    void shouldSplitInterestSymmetricallyOnRefundForActiveLoan() {
        LoanTransactionEnumData refundType = mock(LoanTransactionEnumData.class);
        when(refundType.isRefundForActiveLoans()).thenReturn(true);

        LoanTransactionDTO refundTxn = new LoanTransactionDTO(OFFICE_ID, PAYMENT_TYPE_ID, "L204", TXN_DATE, refundType,
                new BigDecimal("195.00"), new BigDecimal("100.00"), new BigDecimal("95.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, false, Collections.emptyList(), Collections.emptyList(), false, null, null, null, null, null);
        refundTxn.setRediscountFundedInterest(new BigDecimal("70.00"));
        refundTxn.setRediscountIntermediationInterest(new BigDecimal("25.00"));

        processor.createJournalEntriesForLoan(buildLoanDTO(refundTxn));

        assertDoubleEntryBalanced();
        assertHasEntry(true, CashAccountsForLoan.LOAN_PORTFOLIO.getValue(), "100.00");
        assertHasEntry(true, CashAccountsForLoan.INTEREST_ON_LOANS.getValue(), "70.00");
        assertHasEntry(true, CashAccountsForLoan.REDISCOUNT_INTERMEDIATION_INCOME.getValue(), "25.00");
        assertHasEntry(false, CashAccountsForLoan.FUND_SOURCE.getValue(), "195.00");
    }

    private LoanDTO buildLoanDTO(LoanTransactionDTO txn) {
        return new LoanDTO(LOAN_ID, LOAN_PRODUCT_ID, OFFICE_ID, CURRENCY_CODE, true, false, false, List.of(txn), false, false, null, false,
                false, null, null, null);
    }

    private void assertDoubleEntryBalanced() {
        BigDecimal totalDebits = recordedEntries.stream().filter(RecordedEntry::debit).map(RecordedEntry::amount).reduce(BigDecimal.ZERO,
                BigDecimal::add);
        BigDecimal totalCredits = recordedEntries.stream().filter(e -> !e.debit()).map(RecordedEntry::amount).reduce(BigDecimal.ZERO,
                BigDecimal::add);
        assertEquals(0, totalDebits.compareTo(totalCredits), "Double entry mismatch: debits=" + totalDebits + ", credits=" + totalCredits);
    }

    private void assertNoZeroAmountEntries() {
        boolean hasZero = recordedEntries.stream().anyMatch(e -> e.amount().compareTo(BigDecimal.ZERO) == 0);
        assertFalse(hasZero, "Found unexpected 0.00 journal entry: " + recordedEntries);
    }

    private void assertHasEntry(boolean debit, int accountType, String expectedAmount) {
        BigDecimal expected = new BigDecimal(expectedAmount);
        boolean found = recordedEntries.stream()
                .anyMatch(e -> e.debit() == debit && e.accountType() == accountType && e.amount().compareTo(expected) == 0);
        assertTrue(found, "Missing entry (debit=" + debit + ", accountType=" + accountType + ", amount=" + expectedAmount + ") in "
                + recordedEntries);
    }

    private void assertNoEntryForAccount(int accountType) {
        boolean found = recordedEntries.stream().anyMatch(e -> e.accountType() == accountType);
        assertFalse(found, "Unexpected entry for accountType=" + accountType + " in " + recordedEntries);
    }
}
