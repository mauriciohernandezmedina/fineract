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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.common.AccountingConstants.CashAccountsForLoan;
import org.apache.fineract.accounting.journalentry.data.LoanDTO;
import org.apache.fineract.accounting.journalentry.data.LoanTransactionDTO;
import org.apache.fineract.accounting.journalentry.service.AccountingProcessorHelper;
import org.apache.fineract.accounting.journalentry.service.CashBasedAccountingProcessorForLoan;
import org.apache.fineract.accounting.journalentry.service.JournalEntryWritePlatformService;
import org.apache.fineract.accounting.journalentry.service.LoanCommonAccountingHelper;
import org.apache.fineract.accounting.producttoaccountmapping.serialization.ProductToGLAccountMappingFromApiJsonDeserializer;
import org.apache.fineract.accounting.producttoaccountmapping.service.ProductToGLAccountMappingHelper;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.loanaccount.data.LoanTransactionEnumData;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleTransactionProcessorFactory;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransaction;
import org.apache.fineract.portfolio.loanaccount.domain.transactionprocessor.LoanRepaymentScheduleTransactionProcessor;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanRepaymentScheduleHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleGeneratorFactory;
import org.apache.fineract.portfolio.loanaccount.loanschedule.service.LoanScheduleHistoryWritePlatformService;
import org.apache.fineract.portfolio.loanaccount.mapper.LoanTermVariationsMapper;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallmentRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountAccountingService;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountInterestSplitCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountScheduleCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountWritePlatformServiceImpl;
import org.apache.fineract.portfolio.loanaccount.service.ILoanUtilService;
import org.apache.fineract.portfolio.loanaccount.service.LoanAccrualsProcessingService;
import org.apache.fineract.portfolio.loanaccount.service.LoanChargeService;
import org.apache.fineract.portfolio.loanaccount.service.ReprocessLoanTransactionsService;
import org.apache.fineract.portfolio.loanaccount.service.schedule.LoanScheduleComponent;
import org.apache.fineract.portfolio.loanproduct.domain.AdvancedPaymentAllocationsJsonParser;
import org.apache.fineract.portfolio.loanproduct.domain.AdvancedPaymentAllocationsValidator;
import org.apache.fineract.portfolio.loanproduct.serialization.LoanProductDataValidator;
import org.apache.fineract.portfolio.paymentdetail.service.PaymentDetailWritePlatformService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StandardLoanNonRegressionAccountingTest {

    private static final Long LOAN_ID = 10L;
    private static final Long LOAN_PRODUCT_ID = 20L;
    private static final Long OFFICE_ID = 1L;
    private static final Long PAYMENT_TYPE_ID = 5L;
    private static final String CURRENCY_CODE = "USD";
    private static final LocalDate TXN_DATE = LocalDate.of(2026, 5, 10);

    @Mock
    private AccountingProcessorHelper helper;

    @Mock
    private JournalEntryWritePlatformService journalEntryWritePlatformService;

    private CashBasedAccountingProcessorForLoan processor;
    private LoanRediscountInterestSplitCalculator splitCalculator;
    private Office office;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        processor = new CashBasedAccountingProcessorForLoan(helper, journalEntryWritePlatformService,
                new LoanCommonAccountingHelper(helper));
        splitCalculator = new LoanRediscountInterestSplitCalculator();

        office = Office.headOffice("Main Office", TXN_DATE, null);
    }

    @Test
    void shouldReturnNullSplitWhenLoanIsNotRediscounted() {
        Loan loan = mock(Loan.class);
        when(loan.isRediscounted()).thenReturn(false);

        LoanTransaction txn = mock(LoanTransaction.class);
        assertNull(splitCalculator.computeSplit(loan, txn, List.of()));
    }

    @Test
    void shouldKeepStandardLoanDisbursementAndRepaymentAccountingUnchangedWhenNotRediscounted() {
        when(helper.getOfficeById(OFFICE_ID)).thenReturn(office);
        when(helper.getLatestClosureByBranch(OFFICE_ID)).thenReturn(mock(GLClosure.class));

        LoanTransactionEnumData disbType = mock(LoanTransactionEnumData.class);
        when(disbType.isDisbursement()).thenReturn(true);

        LoanTransactionDTO disbTxn = new LoanTransactionDTO(OFFICE_ID, PAYMENT_TYPE_ID, "L100", TXN_DATE, disbType,
                new BigDecimal("1000.00"), new BigDecimal("1000.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                false, Collections.emptyList(), Collections.emptyList(), false, null, null, null, null, null);

        LoanTransactionEnumData repayType = mock(LoanTransactionEnumData.class);
        when(repayType.isRepaymentType()).thenReturn(true);
        when(repayType.isChargeAdjustment()).thenReturn(false);

        LoanTransactionDTO repayTxn = new LoanTransactionDTO(OFFICE_ID, PAYMENT_TYPE_ID, "L101", TXN_DATE.plusMonths(1), repayType,
                new BigDecimal("110.00"), new BigDecimal("100.00"), new BigDecimal("10.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, false, Collections.emptyList(), Collections.emptyList(), false, null, null, null, null, null);

        LoanDTO loanDTO = new LoanDTO(LOAN_ID, LOAN_PRODUCT_ID, OFFICE_ID, CURRENCY_CODE, true, false, false, List.of(disbTxn, repayTxn),
                false, false, null, false, false, null, null, null);

        processor.createJournalEntriesForLoan(loanDTO);

        verify(helper, times(1)).createDebitJournalEntryForLoan(office, CURRENCY_CODE, CashAccountsForLoan.LOAN_PORTFOLIO.getValue(),
                LOAN_PRODUCT_ID, PAYMENT_TYPE_ID, LOAN_ID, "L100", TXN_DATE, new BigDecimal("1000.00"));
        verify(helper, times(1)).createCreditJournalEntryForLoan(office, CURRENCY_CODE, CashAccountsForLoan.FUND_SOURCE.getValue(),
                LOAN_PRODUCT_ID, PAYMENT_TYPE_ID, LOAN_ID, "L100", TXN_DATE, new BigDecimal("1000.00"));
        verify(helper, never()).createCreditJournalEntryForLoan(any(Office.class), anyString(),
                eq(CashAccountsForLoan.REDISCOUNT_LIABILITY.getValue()), anyLong(), any(), anyLong(), anyString(), any(LocalDate.class),
                any(BigDecimal.class));

        verify(helper, times(1)).createCreditJournalEntryForLoan(office, CURRENCY_CODE, CashAccountsForLoan.LOAN_PORTFOLIO,
                LOAN_PRODUCT_ID, PAYMENT_TYPE_ID, LOAN_ID, "L101", TXN_DATE.plusMonths(1), new BigDecimal("100.00"));
        verify(helper, times(1)).createCreditJournalEntryForLoan(office, CURRENCY_CODE, CashAccountsForLoan.INTEREST_ON_LOANS,
                LOAN_PRODUCT_ID, PAYMENT_TYPE_ID, LOAN_ID, "L101", TXN_DATE.plusMonths(1), new BigDecimal("10.00"));
        verify(helper, never()).createCreditJournalEntryForLoan(any(Office.class), anyString(),
                eq(CashAccountsForLoan.REDISCOUNT_INTERMEDIATION_INCOME), anyLong(), any(), anyLong(), anyString(), any(LocalDate.class),
                any(BigDecimal.class));
        verify(helper, never()).createCreditJournalEntryForLoan(any(Office.class), anyString(),
                eq(CashAccountsForLoan.REDISCOUNT_INTERMEDIATION_INCOME.getValue()), anyLong(), any(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class));
    }

    @Test
    void shouldNotRequireFundOrRediscountGlAccountsWhenIsRediscountedIsFalse() {
        final String standardLoanProductJson = """
                {
                  "name": "Standard Cash Loan",
                  "shortName": "STDC",
                  "currencyCode": "USD",
                  "digitsAfterDecimal": 2,
                  "inMultiplesOf": 1,
                  "principal": 1000,
                  "numberOfRepayments": 12,
                  "repaymentEvery": 1,
                  "repaymentFrequencyType": 2,
                  "amortizationType": 1,
                  "interestType": 0,
                  "interestCalculationPeriodType": 1,
                  "transactionProcessingStrategyCode": "mifos-standard-strategy",
                  "graceOnPrincipalPayment": 0,
                  "graceOnInterestPayment": 0,
                  "graceOnInterestCharged": 0,
                  "graceOnArrearsAgeing": 0,
                  "overdueDaysForNPA": 0,
                  "daysInYearType": 1,
                  "daysInMonthType": 1,
                  "isInterestRecalculationEnabled": false,
                  "interestRatePerPeriod": 12,
                  "interestRateFrequencyType": 3,
                  "accountingRule": 2,
                  "fundSourceAccountId": 1,
                  "loanPortfolioAccountId": 2,
                  "transfersInSuspenseAccountId": 3,
                  "interestOnLoanAccountId": 4,
                  "incomeFromFeeAccountId": 5,
                  "incomeFromPenaltyAccountId": 6,
                  "incomeFromRecoveryAccountId": 7,
                  "writeOffAccountId": 8,
                  "overpaymentLiabilityAccountId": 9,
                  "isRediscounted": false,
                  "locale": "en"
                }
                """;

        FromJsonHelper fromJsonHelper = new FromJsonHelper();
        LoanRepaymentScheduleTransactionProcessorFactory processorFactory = mock(LoanRepaymentScheduleTransactionProcessorFactory.class);
        when(processorFactory.determineProcessor("mifos-standard-strategy"))
                .thenReturn(mock(LoanRepaymentScheduleTransactionProcessor.class));

        LoanProductDataValidator validator = new LoanProductDataValidator(fromJsonHelper, processorFactory,
                mock(AdvancedPaymentAllocationsJsonParser.class), mock(AdvancedPaymentAllocationsValidator.class),
                mock(ProductToGLAccountMappingHelper.class));

        JsonCommand command = JsonCommand.from(standardLoanProductJson);
        assertDoesNotThrow(() -> validator.validateForCreate(command));

        ProductToGLAccountMappingFromApiJsonDeserializer glDeserializer = new ProductToGLAccountMappingFromApiJsonDeserializer(
                fromJsonHelper);
        assertDoesNotThrow(() -> glDeserializer.validateForLoanProductCreate(standardLoanProductJson));
    }

    @Test
    void shouldNotCreateObligationOrRateHistoryOnStandardLoanDisbursementOrUndo() {
        LoanRediscountObligationRepository obligationRepo = mock(LoanRediscountObligationRepository.class);
        LoanRediscountRateHistoryRepository rateHistoryRepo = mock(LoanRediscountRateHistoryRepository.class);
        LoanRediscountWritePlatformServiceImpl rediscountService = new LoanRediscountWritePlatformServiceImpl(
                mock(PlatformSecurityContext.class), new FromJsonHelper(), mock(LoanRepositoryWrapper.class), obligationRepo,
                mock(LoanRediscountInstallmentRepository.class), mock(LoanRediscountTransactionRepository.class), rateHistoryRepo,
                new LoanRediscountScheduleCalculator(), mock(LoanRediscountAccountingService.class),
                mock(PaymentDetailWritePlatformService.class), mock(ILoanUtilService.class), new LoanTermVariationsMapper(),
                mock(LoanScheduleGeneratorFactory.class), mock(LoanRepaymentScheduleTransactionProcessorFactory.class),
                mock(LoanScheduleComponent.class), mock(ReprocessLoanTransactionsService.class),
                mock(LoanScheduleHistoryWritePlatformService.class), mock(LoanRepaymentScheduleHistoryRepository.class),
                mock(LoanChargeService.class), mock(LoanAccrualsProcessingService.class));

        Loan standardLoan = mock(Loan.class);
        when(standardLoan.isRediscounted()).thenReturn(false);

        rediscountService.createObligationOnDisbursement(standardLoan, TXN_DATE, true);
        rediscountService.validateCanUndoLoanDisbursal(standardLoan);
        rediscountService.handleUndoLoanDisbursal(standardLoan);

        verify(obligationRepo, never()).save(any());
        verify(rateHistoryRepo, never()).save(any());
        verify(rateHistoryRepo, never()).deleteByLoanId(anyLong());
    }
}
