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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.gson.JsonElement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.common.AccountingConstants.CashAccountsForLoan;
import org.apache.fineract.accounting.common.AccountingRuleType;
import org.apache.fineract.accounting.journalentry.data.LoanDTO;
import org.apache.fineract.accounting.journalentry.data.LoanTransactionDTO;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryRepository;
import org.apache.fineract.accounting.journalentry.service.AccountingProcessorHelper;
import org.apache.fineract.accounting.journalentry.service.CashBasedAccountingProcessorForLoan;
import org.apache.fineract.accounting.journalentry.service.JournalEntryWritePlatformService;
import org.apache.fineract.accounting.journalentry.service.LoanCommonAccountingHelper;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.holiday.domain.Holiday;
import org.apache.fineract.organisation.monetary.data.CurrencyData;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.monetary.mapper.CurrencyMapper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.workingdays.domain.WorkingDays;
import org.apache.fineract.portfolio.accountdetails.domain.AccountType;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.common.domain.DaysInMonthType;
import org.apache.fineract.portfolio.common.domain.DaysInYearCustomStrategyType;
import org.apache.fineract.portfolio.common.domain.DaysInYearType;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.fund.domain.Fund;
import org.apache.fineract.portfolio.loanaccount.data.HolidayDetailDTO;
import org.apache.fineract.portfolio.loanaccount.data.LoanTransactionEnumData;
import org.apache.fineract.portfolio.loanaccount.data.ScheduleGeneratorDTO;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanChargeOffBehaviour;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleTransactionProcessorFactory;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanStatus;
import org.apache.fineract.portfolio.loanaccount.domain.LoanSummary;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransaction;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionToRepaymentScheduleMapping;
import org.apache.fineract.portfolio.loanaccount.domain.transactionprocessor.impl.InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.CumulativeDecliningBalanceInterestLoanScheduleGenerator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.DefaultPaymentPeriodsInOneYearCalculator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.DefaultScheduledDateGenerator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanApplicationTerms;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanRepaymentScheduleHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleGeneratorFactory;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleModel;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleModelPeriod;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleProcessingType;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleType;
import org.apache.fineract.portfolio.loanaccount.loanschedule.service.LoanScheduleHistoryWritePlatformService;
import org.apache.fineract.portfolio.loanaccount.mapper.LoanTermVariationsMapper;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchRateChangeResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountRateChangePreviewData;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallmentRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationStatus;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountAccountingService;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountInterestSplitCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountInterestSplitCalculator.InterestSplit;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountReadPlatformServiceImpl;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountScheduleCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountWritePlatformServiceImpl;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanChargeValidator;
import org.apache.fineract.portfolio.loanaccount.service.ILoanUtilService;
import org.apache.fineract.portfolio.loanaccount.service.LoanAccrualsProcessingService;
import org.apache.fineract.portfolio.loanaccount.service.LoanBalanceService;
import org.apache.fineract.portfolio.loanaccount.service.LoanChargeService;
import org.apache.fineract.portfolio.loanaccount.service.ReprocessLoanTransactionsService;
import org.apache.fineract.portfolio.loanaccount.service.schedule.LoanScheduleComponent;
import org.apache.fineract.portfolio.loanproduct.domain.AmortizationMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestMethod;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProduct;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.apache.fineract.portfolio.loanproduct.domain.RepaymentStartDateType;
import org.apache.fineract.portfolio.paymentdetail.service.PaymentDetailWritePlatformService;
import org.apache.fineract.portfolio.paymenttype.service.PaymentTypeReadService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LoanRediscountClientRateChangeTest {

    private static final LocalDate DISBURSEMENT_DATE = LocalDate.of(2026, 1, 1);
    private static final MonetaryCurrency USD = new MonetaryCurrency("USD", 2, null);

    @Mock
    private PlatformSecurityContext context;
    @Mock
    private LoanRepositoryWrapper loanRepositoryWrapper;
    @Mock
    private LoanRediscountObligationRepository obligationRepository;
    @Mock
    private LoanRediscountInstallmentRepository installmentRepository;
    @Mock
    private LoanRediscountTransactionRepository transactionRepository;
    @Mock
    private LoanRediscountRateHistoryRepository rateHistoryRepository;
    @Mock
    private AccountingProcessorHelper accountingProcessorHelper;
    @Mock
    private JournalEntryRepository journalEntryRepository;
    @Mock
    private PaymentDetailWritePlatformService paymentDetailWritePlatformService;
    @Mock
    private ILoanUtilService loanUtilService;
    @Mock
    private LoanScheduleGeneratorFactory loanScheduleFactory;
    @Mock
    private LoanRepaymentScheduleTransactionProcessorFactory transactionProcessorFactory;
    @Mock
    private ReprocessLoanTransactionsService reprocessLoanTransactionsService;
    @Mock
    private LoanBalanceService loanBalanceService;
    @Mock
    private LoanScheduleHistoryWritePlatformService loanScheduleHistoryWritePlatformService;
    @Mock
    private LoanRepaymentScheduleHistoryRepository loanRepaymentScheduleHistoryRepository;
    @Mock
    private LoanChargeService loanChargeService;
    @Mock
    private LoanAccrualsProcessingService loanAccrualsProcessingService;
    @Mock
    private PaymentTypeReadService paymentTypeReadService;
    @Mock
    private JdbcTemplate jdbcTemplate;

    private FromJsonHelper fromJsonHelper;
    private LoanRediscountScheduleCalculator scheduleCalculator;
    private LoanRediscountInterestSplitCalculator splitCalculator;
    private LoanRediscountWritePlatformServiceImpl writeService;
    private LoanRediscountReadPlatformServiceImpl readService;

    private Map<Long, LoanRediscountObligation> storedObligationsByLoanId;
    private List<LoanRediscountRateHistory> storedRateHistory;
    private AtomicLong idSeq;
    private Office headOffice;
    private CumulativeDecliningBalanceInterestLoanScheduleGenerator realGenerator;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 2, 1))));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        fromJsonHelper = new FromJsonHelper();
        scheduleCalculator = new LoanRediscountScheduleCalculator();
        splitCalculator = new LoanRediscountInterestSplitCalculator();
        LoanRediscountAccountingService accountingService = new LoanRediscountAccountingService(accountingProcessorHelper,
                journalEntryRepository);
        LoanScheduleComponent loanScheduleComponent = new LoanScheduleComponent(loanBalanceService);
        writeService = new LoanRediscountWritePlatformServiceImpl(context, fromJsonHelper, loanRepositoryWrapper, obligationRepository,
                installmentRepository, transactionRepository, rateHistoryRepository, scheduleCalculator, accountingService,
                paymentDetailWritePlatformService, loanUtilService, new LoanTermVariationsMapper(), loanScheduleFactory,
                transactionProcessorFactory, loanScheduleComponent, reprocessLoanTransactionsService,
                loanScheduleHistoryWritePlatformService, loanRepaymentScheduleHistoryRepository, loanChargeService,
                loanAccrualsProcessingService);
        readService = new LoanRediscountReadPlatformServiceImpl(context, loanRepositoryWrapper, obligationRepository, rateHistoryRepository,
                paymentTypeReadService, jdbcTemplate);

        storedObligationsByLoanId = new HashMap<>();
        storedRateHistory = new ArrayList<>();
        idSeq = new AtomicLong(100L);

        headOffice = Office.headOffice("Main", DISBURSEMENT_DATE, null);
        ReflectionTestUtils.setField(headOffice, "id", 1L);

        lenient().when(obligationRepository.save(any(LoanRediscountObligation.class))).thenAnswer(inv -> {
            LoanRediscountObligation ob = inv.getArgument(0);
            assignIds(ob);
            storedObligationsByLoanId.put(ob.getLoan().getId(), ob);
            return ob;
        });
        lenient().when(obligationRepository.findByLoanId(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(storedObligationsByLoanId.get(inv.getArgument(0))));
        lenient().when(rateHistoryRepository.save(any(LoanRediscountRateHistory.class))).thenAnswer(inv -> {
            LoanRediscountRateHistory rh = inv.getArgument(0);
            if (rh.getId() == null) {
                ReflectionTestUtils.setField(rh, "id", idSeq.incrementAndGet());
            }
            storedRateHistory.add(rh);
            return rh;
        });
        lenient().when(rateHistoryRepository.findByLoanIdOrderByEffectiveFromDateAscIdAsc(anyLong())).thenAnswer(inv -> {
            Long lid = inv.getArgument(0);
            return storedRateHistory.stream().filter(rh -> lid.equals(rh.getLoanId())).toList();
        });
        lenient().when(loanScheduleHistoryWritePlatformService.createLoanScheduleArchive(any(), any(), any())).thenReturn(List.of());

        realGenerator = setupRealCumulativeGenerator();
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void changeClientRateShouldKeepMirrorInstallmentsAndFundingRateImmutableWhileConservingClientPrincipal() {
        Loan loan = buildEqualInstallmentLoan(500L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"), 12);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(500L, true)).thenReturn(loan);
        writeService.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);

        LoanRediscountObligation obligation = storedObligationsByLoanId.get(500L);
        List<MirrorSnapshot> mirrorBefore = snapshotMirror(obligation);
        BigDecimal clientPrincipalBefore = sumClientPrincipal(loan);
        BigDecimal inst1InterestBefore = getClientInstallment(loan, 1).getInterestCharged();
        BigDecimal inst3InterestBefore = getClientInstallment(loan, 3).getInterestCharged();

        // Change client rate from 9.5% to 12.0% effective from installment 3 (2026-03-01)
        writeService.changeClientRate(500L, jsonCmd("""
                {
                  "effectiveFromDate": "2026-03-01",
                  "newClientAnnualRate": 12.0
                }
                """));

        // 1. Mirror liability and funding rate must be 100% immutable
        assertEquals(0, new BigDecimal("7.00").compareTo(obligation.getCurrentFundingRate()));
        assertEquals(0, new BigDecimal("7.00").compareTo(loan.getRediscountFundingRate()));
        List<MirrorSnapshot> mirrorAfter = snapshotMirror(obligation);
        assertEquals(mirrorBefore, mirrorAfter, "Mirror installments must remain 100% identical");

        // 2. Client principal must be conserved to the exact cent
        assertEquals(0, clientPrincipalBefore.compareTo(sumClientPrincipal(loan)));
        assertEquals(0, new BigDecimal("10000.00").compareTo(sumClientPrincipal(loan)));

        // 3. Retained installments unchanged, future installments reflect higher 12.0% rate
        assertEquals(0, inst1InterestBefore.compareTo(getClientInstallment(loan, 1).getInterestCharged()));
        assertTrue(getClientInstallment(loan, 3).getInterestCharged().compareTo(inst3InterestBefore) > 0,
                "Installment 3 interest should increase when client rate increases from 9.5% to 12.0%");

        // 4. Rate history recorded with fixed fundingRate=7.00, new clientRate=12.00, passToClient=true
        List<LoanRediscountRateHistory> history = storedRateHistory.stream().filter(rh -> Long.valueOf(500L).equals(rh.getLoanId()))
                .toList();
        assertEquals(2, history.size());
        LoanRediscountRateHistory latest = history.get(1);
        assertEquals(LocalDate.of(2026, 3, 1), latest.getEffectiveFromDate());
        assertEquals(0, new BigDecimal("7.00").compareTo(latest.getFundingAnnualRate()));
        assertEquals(0, new BigDecimal("12.0").compareTo(latest.getClientAnnualRate()));
        assertTrue(latest.isPassToClient());
    }

    @Test
    void shouldPreserveExactDoubleEntryAndPennyConservationWithOddAmountsBeforeAndAfterClientRateChange() {
        Loan loan = buildEqualInstallmentLoan(501L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"), 12);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(501L, true)).thenReturn(loan);
        writeService.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);

        writeService.changeClientRate(501L, jsonCmd("""
                {
                  "effectiveFromDate": "2026-03-01",
                  "newClientAnnualRate": 12.0
                }
                """));

        List<LoanRediscountRateHistory> history = storedRateHistory.stream().filter(rh -> Long.valueOf(501L).equals(rh.getLoanId()))
                .toList();

        // Odd amounts producing repeating decimals for both 7.0/9.5 and 7.0/12.0
        for (BigDecimal oddInterest : List.of(new BigDecimal("333.33"), new BigDecimal("1000.01"))) {
            // Prior installment (fromDate = 2026-01-01) -> uses 7.0 / 9.5
            LoanTransaction oldTxn = mockRepaymentTxn(LocalDate.of(2026, 4, 10), oddInterest, LocalDate.of(2026, 1, 1));
            InterestSplit oldSplit = splitCalculator.computeSplit(loan, oldTxn, history);
            assertNotNull(oldSplit);
            assertEquals(0, oddInterest.compareTo(oldSplit.fundedInterest().add(oldSplit.intermediationInterest())),
                    "Penny conservation failed for old tranche on " + oddInterest);
            assertTrue(oldSplit.fundedInterest().compareTo(BigDecimal.ZERO) > 0);
            assertTrue(oldSplit.intermediationInterest().compareTo(BigDecimal.ZERO) > 0);
            assertCashAccountingDoubleEntry(oddInterest, oldSplit.fundedInterest(), oldSplit.intermediationInterest(), false);

            // New installment (fromDate = 2026-03-01) -> uses 7.0 / 12.0
            LoanTransaction newTxn = mockRepaymentTxn(LocalDate.of(2026, 4, 10), oddInterest, LocalDate.of(2026, 3, 1));
            InterestSplit newSplit = splitCalculator.computeSplit(loan, newTxn, history);
            assertNotNull(newSplit);
            assertEquals(0, oddInterest.compareTo(newSplit.fundedInterest().add(newSplit.intermediationInterest())),
                    "Penny conservation failed for new tranche on " + oddInterest);
            // Higher client rate (12% vs 9.5%) -> smaller funded proportion, larger intermediation proportion
            assertTrue(newSplit.fundedInterest().compareTo(oldSplit.fundedInterest()) < 0);
            assertTrue(newSplit.intermediationInterest().compareTo(oldSplit.intermediationInterest()) > 0);
            assertCashAccountingDoubleEntry(oddInterest, newSplit.fundedInterest(), newSplit.intermediationInterest(), false);
        }
    }

    @Test
    void compositionClientRateChangeFollowedByFundingRateChangeShouldPreserveNewMargin() {
        Loan loan = buildEqualInstallmentLoan(502L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"), 12);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(502L, true)).thenReturn(loan);
        writeService.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);

        // Step 1: Client exits institution -> client rate 9.5% -> 12.0% (margin becomes 5.0%, funding fixed at 7.0%)
        writeService.changeClientRate(502L, jsonCmd("""
                {
                  "effectiveFromDate": "2026-03-01",
                  "newClientAnnualRate": 12.0
                }
                """));

        // Step 2: Fund increases funding rate 7.0% -> 7.5% with passToClient = true -> client rate must become 12.5%
        writeService.changeRate(502L, jsonCmd("""
                {
                  "effectiveFromDate": "2026-05-01",
                  "newFundingAnnualRate": 7.5,
                  "passToClient": true
                }
                """));

        LoanRediscountObligation obligation = storedObligationsByLoanId.get(502L);
        assertEquals(0, new BigDecimal("7.5").compareTo(obligation.getCurrentFundingRate()));

        List<LoanRediscountRateHistory> history = storedRateHistory.stream().filter(rh -> Long.valueOf(502L).equals(rh.getLoanId()))
                .toList();
        assertEquals(3, history.size());
        LoanRediscountRateHistory last = history.get(2);
        assertEquals(0, new BigDecimal("7.5").compareTo(last.getFundingAnnualRate()));
        assertEquals(0, new BigDecimal("12.5").compareTo(last.getClientAnnualRate()));
        assertTrue(last.isPassToClient());
        assertEquals(0, new BigDecimal("10000.00").compareTo(sumClientPrincipal(loan)));
    }

    @Test
    void zeroMarginBoundaryShouldBeAllowedAndPostNoZeroAmountIntermediationEntry() {
        Loan loan = buildEqualInstallmentLoan(503L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"), 12);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(503L, true)).thenReturn(loan);
        writeService.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);

        // Set client rate equal to funding rate (7.0% -> 0% margin)
        writeService.changeClientRate(503L, jsonCmd("""
                {
                  "effectiveFromDate": "2026-03-01",
                  "newClientAnnualRate": 7.0
                }
                """));

        List<LoanRediscountRateHistory> history = storedRateHistory.stream().filter(rh -> Long.valueOf(503L).equals(rh.getLoanId()))
                .toList();
        BigDecimal totalInterest = new BigDecimal("333.33");
        LoanTransaction txn = mockRepaymentTxn(LocalDate.of(2026, 4, 1), totalInterest, LocalDate.of(2026, 3, 1));
        InterestSplit split = splitCalculator.computeSplit(loan, txn, history);

        assertNotNull(split);
        assertEquals(0, totalInterest.compareTo(split.fundedInterest()));
        assertEquals(0, BigDecimal.ZERO.compareTo(split.intermediationInterest()));
        assertCashAccountingDoubleEntry(totalInterest, split.fundedInterest(), split.intermediationInterest(), true);
    }

    @Test
    void fundVsClientPaymentMismatchShouldStillAllowClientRateChangeOnUnpaidFutureClientInstallments() {
        Loan loan = buildEqualInstallmentLoan(504L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"), 12);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(504L, true)).thenReturn(loan);
        writeService.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);

        LoanRediscountObligation obligation = storedObligationsByLoanId.get(504L);
        // Institution already paid mirror installments 1 and 2 to the Fund, while client has not paid anything yet
        for (LoanRediscountInstallment mirror : obligation.getInstallments()) {
            if (mirror.getInstallmentNumber() <= 2) {
                mirror.applyPayment(mirror.getPrincipalOutstanding(), mirror.getInterestOutstanding(), LocalDate.of(2026, 3, 1));
            }
        }
        List<MirrorSnapshot> mirrorBefore = snapshotMirror(obligation);

        // Changing client rate from installment 3 (2026-03-01) must succeed
        writeService.changeClientRate(504L, jsonCmd("""
                {
                  "effectiveFromDate": "2026-03-01",
                  "newClientAnnualRate": 12.0
                }
                """));

        assertEquals(mirrorBefore, snapshotMirror(obligation));
        assertEquals(0, new BigDecimal("10000.00").compareTo(sumClientPrincipal(loan)));
    }

    @Test
    void deterministicNegativeValidationsShouldRejectInvalidClientRateChanges() {
        // 1. Below funding rate
        Loan loan = buildEqualInstallmentLoan(505L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"), 12);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(505L, true)).thenReturn(loan);
        writeService.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);

        GeneralPlatformDomainRuleException belowEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> writeService.changeClientRate(505L, jsonCmd("""
                        {
                          "effectiveFromDate": "2026-03-01",
                          "newClientAnnualRate": 6.5
                        }
                        """)));
        assertEquals("error.msg.loan.rediscount.client.rate.below.funding.rate", belowEx.getGlobalisationMessageCode());

        // 2. Unchanged client rate
        GeneralPlatformDomainRuleException unchangedEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> writeService.changeClientRate(505L, jsonCmd("""
                        {
                          "effectiveFromDate": "2026-03-01",
                          "newClientAnnualRate": 9.5
                        }
                        """)));
        assertEquals("error.msg.loan.rediscount.client.rate.unchanged", unchangedEx.getGlobalisationMessageCode());

        // 3. Partially paid client installment -> no eligible installment
        LoanRepaymentScheduleInstallment inst3 = getClientInstallment(loan, 3);
        ReflectionTestUtils.setField(inst3, "interestPaid", new BigDecimal("10.00"));
        GeneralPlatformDomainRuleException paidEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> writeService.changeClientRate(505L, jsonCmd("""
                        {
                          "effectiveFromDate": "2026-03-01",
                          "newClientAnnualRate": 12.0
                        }
                        """)));
        assertEquals("error.msg.loan.rediscount.no.eligible.installment.for.rate.change", paidEx.getGlobalisationMessageCode());

        // 4. Progressive schedule not supported
        Loan progressiveLoan = buildEqualInstallmentLoan(506L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"),
                12);
        ReflectionTestUtils.setField(progressiveLoan.getLoanRepaymentScheduleDetail(), "loanScheduleType", LoanScheduleType.PROGRESSIVE);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(506L, true)).thenReturn(progressiveLoan);
        writeService.createObligationOnDisbursement(progressiveLoan, DISBURSEMENT_DATE, true);

        GeneralPlatformDomainRuleException progEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> writeService.changeClientRate(506L, jsonCmd("""
                        {
                          "effectiveFromDate": "2026-03-01",
                          "newClientAnnualRate": 12.0
                        }
                        """)));
        assertEquals("error.msg.loan.rediscount.progressive.rate.change.not.supported", progEx.getGlobalisationMessageCode());

        // 5. Closed obligation
        LoanRediscountObligation closedOb = storedObligationsByLoanId.get(505L);
        closedOb.setStatusEnum(LoanRediscountObligationStatus.CLOSED.getValue());
        GeneralPlatformDomainRuleException closedEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> writeService.changeClientRate(505L, jsonCmd("""
                        {
                          "effectiveFromDate": "2026-03-01",
                          "newClientAnnualRate": 12.0
                        }
                        """)));
        assertEquals("error.msg.loan.rediscount.obligation.closed.or.cancelled", closedEx.getGlobalisationMessageCode());
    }

    @Test
    void previewAndBatchChangeClientRateShouldFilterByClientTypeAndHandleMixedBatchWithoutAbortingValidLoans() {
        // Loan 601: eligible (funding 7.0%, client 9.5% -> target 10.0%)
        Loan eligibleLoan = buildEqualInstallmentLoan(601L, new BigDecimal("10000.00"), new BigDecimal("9.50"), new BigDecimal("7.00"), 12);
        // Loan 602: funding 11.0% > newClientRate 10.0% -> skipped (below.funding.rate)
        Loan belowFundingLoan = buildEqualInstallmentLoan(602L, new BigDecimal("10000.00"), new BigDecimal("12.50"),
                new BigDecimal("11.00"), 12);
        // Loan 603: already at client rate 10.0% -> skipped (client.rate.unchanged)
        Loan unchangedLoan = buildEqualInstallmentLoan(603L, new BigDecimal("10000.00"), new BigDecimal("10.00"), new BigDecimal("7.00"),
                12);

        writeService.createObligationOnDisbursement(eligibleLoan, DISBURSEMENT_DATE, true);
        writeService.createObligationOnDisbursement(belowFundingLoan, DISBURSEMENT_DATE, true);
        writeService.createObligationOnDisbursement(unchangedLoan, DISBURSEMENT_DATE, true);

        List<LoanRediscountObligation> mixedList = List.of(storedObligationsByLoanId.get(601L), storedObligationsByLoanId.get(602L),
                storedObligationsByLoanId.get(603L));
        Long exEmployeeClientTypeId = 42L;
        when(obligationRepository.findFilteredWithClientType(eq(2L), eq(1L), eq(exEmployeeClientTypeId), any())).thenReturn(mixedList);

        // 1. Preview
        List<RediscountRateChangePreviewData> previews = readService.previewClientRateChange(2L, 1L, exEmployeeClientTypeId,
                LocalDate.of(2026, 3, 1), new BigDecimal("10.00"));
        assertEquals(3, previews.size());

        RediscountRateChangePreviewData p1 = previews.get(0);
        assertEquals(601L, p1.getLoanId());
        assertTrue(p1.isEligible());
        assertNull(p1.getIneligibleReason());
        assertEquals(0, new BigDecimal("7.00").compareTo(p1.getProjectedFundingRate()));
        assertEquals(0, new BigDecimal("10.00").compareTo(p1.getProjectedClientRate()));
        assertTrue(p1.isPassToClient());
        assertEquals(3, p1.getEffectiveFromInstallmentNumber());
        assertEquals(10, p1.getAffectedInstallmentsCount());

        RediscountRateChangePreviewData p2 = previews.get(1);
        assertEquals(602L, p2.getLoanId());
        assertFalse(p2.isEligible());
        assertEquals("error.msg.loan.rediscount.client.rate.below.funding.rate", p2.getIneligibleReason());

        RediscountRateChangePreviewData p3 = previews.get(2);
        assertEquals(603L, p3.getLoanId());
        assertFalse(p3.isEligible());
        assertEquals("error.msg.loan.rediscount.client.rate.unchanged", p3.getIneligibleReason());

        // 2. Batch apply across mixed list
        RediscountBatchRateChangeResultData batchResult = writeService.batchChangeClientRate(jsonCmd("""
                {
                  "fundId": 2,
                  "productId": 1,
                  "clientTypeId": 42,
                  "effectiveFromDate": "2026-03-01",
                  "newClientAnnualRate": 10.00
                }
                """));
        verify(obligationRepository, times(2)).findFilteredWithClientType(eq(2L), eq(1L), eq(exEmployeeClientTypeId), any());
        assertEquals(3, batchResult.getMatchedCount());
        assertEquals(1, batchResult.getUpdatedCount());
        assertEquals(2, batchResult.getSkippedCount());
        assertEquals(List.of(601L), batchResult.getUpdatedLoanIds());
        assertEquals(0, new BigDecimal("10.00").compareTo(batchResult.getNewClientAnnualRate()));
        assertNull(batchResult.getNewFundingAnnualRate());
        assertTrue(batchResult.isPassToClient());

        // 3. Batch apply with explicit loanIds filter excluding 601
        RediscountBatchRateChangeResultData filteredResult = writeService.batchChangeClientRate(jsonCmd("""
                {
                  "fundId": 2,
                  "productId": 1,
                  "clientTypeId": 42,
                  "loanIds": [602, 603],
                  "effectiveFromDate": "2026-03-01",
                  "newClientAnnualRate": 10.00
                }
                """));
        assertEquals(2, filteredResult.getMatchedCount());
        assertEquals(0, filteredResult.getUpdatedCount());
        assertEquals(2, filteredResult.getSkippedCount());
        assertTrue(filteredResult.getUpdatedLoanIds().isEmpty());
    }

    private void assertCashAccountingDoubleEntry(final BigDecimal totalInterest, final BigDecimal fundedInterest,
            final BigDecimal intermediationInterest, final boolean expectZeroIntermediation) {
        AccountingProcessorHelper helper = mock(AccountingProcessorHelper.class);
        JournalEntryWritePlatformService jeWriteService = mock(JournalEntryWritePlatformService.class);
        CashBasedAccountingProcessorForLoan processor = new CashBasedAccountingProcessorForLoan(helper, jeWriteService,
                new LoanCommonAccountingHelper(helper));

        record Entry(boolean debit, int accountType, BigDecimal amount) {
        }
        List<Entry> entries = new ArrayList<>();
        Office office = Office.headOffice("Main Office", LocalDate.of(2026, 4, 10), null);
        when(helper.getOfficeById(1L)).thenReturn(office);
        when(helper.getLatestClosureByBranch(1L)).thenReturn(mock(GLClosure.class));

        lenient().doAnswer(inv -> {
            entries.add(new Entry(true, inv.getArgument(2), inv.getArgument(8)));
            return null;
        }).when(helper).createDebitJournalEntryForLoan(any(Office.class), anyString(), anyInt(), anyLong(), any(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class));
        lenient().doAnswer(inv -> {
            entries.add(new Entry(false, inv.getArgument(2), inv.getArgument(8)));
            return null;
        }).when(helper).createCreditJournalEntryForLoan(any(Office.class), anyString(), anyInt(), anyLong(), any(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class));
        lenient().doAnswer(inv -> {
            CashAccountsForLoan type = inv.getArgument(2);
            entries.add(new Entry(false, type.getValue(), inv.getArgument(8)));
            return null;
        }).when(helper).createCreditJournalEntryForLoan(any(Office.class), anyString(), any(CashAccountsForLoan.class), anyLong(), any(),
                anyLong(), anyString(), any(LocalDate.class), any(BigDecimal.class));
        lenient().doAnswer(inv -> {
            entries.add(new Entry(false, inv.getArgument(2), inv.getArgument(7)));
            return null;
        }).when(helper).createCreditJournalEntryForLoanCharges(any(Office.class), anyString(), anyInt(), anyLong(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class), anyList());

        LoanTransactionEnumData repaymentType = mock(LoanTransactionEnumData.class);
        when(repaymentType.isRepaymentType()).thenReturn(true);

        BigDecimal principal = new BigDecimal("500.00");
        BigDecimal total = principal.add(totalInterest);
        LoanTransactionDTO txnDto = new LoanTransactionDTO(1L, 3L, "L900", LocalDate.of(2026, 4, 10), repaymentType, total, principal,
                totalInterest, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, Collections.emptyList(), Collections.emptyList(),
                false, null, null, null, null, null);
        txnDto.setRediscountFundedInterest(fundedInterest);
        txnDto.setRediscountIntermediationInterest(intermediationInterest);

        LoanDTO loanDto = new LoanDTO(501L, 1L, 1L, "USD", true, false, false, List.of(txnDto), false, false, null, false, false, null,
                null, null);
        processor.createJournalEntriesForLoan(loanDto);

        BigDecimal debits = entries.stream().filter(Entry::debit).map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = entries.stream().filter(e -> !e.debit()).map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, debits.compareTo(credits), "Double entry unbalanced: debits=" + debits + " credits=" + credits);
        assertTrue(entries.stream().allMatch(e -> e.amount().compareTo(BigDecimal.ZERO) > 0), "Zero-amount journal entry is forbidden");

        boolean hasIntermediationEntry = entries.stream()
                .anyMatch(e -> !e.debit() && e.accountType() == CashAccountsForLoan.REDISCOUNT_INTERMEDIATION_INCOME.getValue());
        assertEquals(!expectZeroIntermediation, hasIntermediationEntry);
    }

    private LoanTransaction mockRepaymentTxn(final LocalDate txnDate, final BigDecimal interestPortion, final LocalDate instFromDate) {
        LoanRepaymentScheduleInstallment inst = mock(LoanRepaymentScheduleInstallment.class);
        when(inst.getFromDate()).thenReturn(instFromDate);
        LoanTransactionToRepaymentScheduleMapping mapping = mock(LoanTransactionToRepaymentScheduleMapping.class);
        when(mapping.getInterestPortion()).thenReturn(interestPortion);
        when(mapping.getLoanRepaymentScheduleInstallment()).thenReturn(inst);
        LoanTransaction txn = mock(LoanTransaction.class);
        when(txn.getInterestPortion()).thenReturn(interestPortion);
        lenient().when(txn.getTransactionDate()).thenReturn(txnDate);
        when(txn.getLoanTransactionToRepaymentScheduleMappings()).thenReturn(Set.of(mapping));
        return txn;
    }

    private record MirrorSnapshot(int installmentNumber, LocalDate fromDate, LocalDate dueDate, BigDecimal principal, BigDecimal interest,
            BigDecimal fundingRate) {
    }

    private List<MirrorSnapshot> snapshotMirror(final LoanRediscountObligation obligation) {
        return obligation.getInstallments().stream().map(i -> new MirrorSnapshot(i.getInstallmentNumber(), i.getFromDate(), i.getDueDate(),
                i.getPrincipalAmount(), i.getInterestCharged(), i.getFundingAnnualRate())).toList();
    }

    private LoanRepaymentScheduleInstallment getClientInstallment(final Loan loan, final int number) {
        return loan.getRepaymentScheduleInstallments().stream()
                .filter(ci -> !ci.isDownPayment() && !ci.isAdditional() && Integer.valueOf(number).equals(ci.getInstallmentNumber()))
                .findFirst().orElseThrow();
    }

    private BigDecimal sumClientPrincipal(final Loan loan) {
        return loan.getRepaymentScheduleInstallments().stream().filter(ci -> !ci.isDownPayment() && !ci.isAdditional())
                .map(LoanRepaymentScheduleInstallment::getPrincipal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private CumulativeDecliningBalanceInterestLoanScheduleGenerator setupRealCumulativeGenerator() {
        CurrencyData usdData = new CurrencyData("USD", "US Dollar", 2, 1, "$", "USD");
        CurrencyMapper currencyMapper = mock(CurrencyMapper.class);
        lenient().when(currencyMapper.map(any(MonetaryCurrency.class))).thenReturn(usdData);
        CumulativeDecliningBalanceInterestLoanScheduleGenerator generator = new CumulativeDecliningBalanceInterestLoanScheduleGenerator(
                new DefaultScheduledDateGenerator(), new DefaultPaymentPeriodsInOneYearCalculator(), mock(LoanTransactionRepository.class),
                currencyMapper);
        lenient().when(loanScheduleFactory.create(LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE)).thenReturn(generator);
        lenient().when(transactionProcessorFactory.determineProcessor(any()))
                .thenReturn(new InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor(mock(ExternalIdFactory.class),
                        mock(LoanChargeValidator.class), loanBalanceService));
        lenient().when(loanUtilService.buildScheduleGeneratorDTO(any(Loan.class), any())).thenAnswer(inv -> {
            Loan l = inv.getArgument(0);
            LocalDate recalcFrom = inv.getArgument(1);
            return new ScheduleGeneratorDTO(loanScheduleFactory, usdData, recalcFrom,
                    new HolidayDetailDTO(false, List.<Holiday>of(),
                            new WorkingDays("FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,TU,WE,TH,FR,SA,SU", 1, false, false)),
                    null, null, l.getExpectedFirstRepaymentOnDate(), null, 0L, null, null, null, false, 30, false, false, false, false,
                    false);
        });
        return generator;
    }

    private Loan buildEqualInstallmentLoan(final Long loanId, final BigDecimal principal, final BigDecimal clientRate,
            final BigDecimal fundingRate, final int numberOfRepayments) {
        Loan loan = buildRediscountedLoan(loanId, principal, clientRate, fundingRate, numberOfRepayments, LoanScheduleType.CUMULATIVE);
        ScheduleGeneratorDTO dto = loanUtilService.buildScheduleGeneratorDTO(loan, null);
        LoanApplicationTerms terms = new LoanTermVariationsMapper().constructLoanApplicationTerms(dto, loan);
        LoanScheduleModel model = realGenerator.generate(MoneyHelper.getMathContext(), terms, new HashSet<>(), dto.getHolidayDetailDTO());
        List<LoanRepaymentScheduleInstallment> installments = new ArrayList<>();
        for (LoanScheduleModelPeriod period : model.getPeriods()) {
            if (period.isRepaymentPeriod()) {
                installments.add(new LoanRepaymentScheduleInstallment(loan, period.periodNumber(), period.periodFromDate(),
                        period.periodDueDate(), period.principalDue(), period.interestDue(), period.feeChargesDue(),
                        period.penaltyChargesDue(), false, Set.of()));
            }
        }
        ReflectionTestUtils.setField(loan, "repaymentScheduleInstallments", installments);
        return loan;
    }

    private Loan buildRediscountedLoan(final Long loanId, final BigDecimal principal, final BigDecimal clientRate,
            final BigDecimal fundingRate, final int numberOfRepayments, final LoanScheduleType scheduleType) {
        LoanProductRelatedDetail detail = new LoanProductRelatedDetail(USD, principal, clientRate, PeriodFrequencyType.YEARS, clientRate,
                InterestMethod.DECLINING_BALANCE, InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, false, 1,
                PeriodFrequencyType.MONTHS, numberOfRepayments, 0, 0, 0, 0, AmortizationMethod.EQUAL_INSTALLMENTS, BigDecimal.ZERO, 0,
                DaysInMonthType.DAYS_30.getValue(), DaysInYearType.DAYS_365.getValue(), false, false, false, null, false, scheduleType,
                LoanScheduleProcessingType.HORIZONTAL, 0, false, List.of(), LoanChargeOffBehaviour.REGULAR, false,
                DaysInYearCustomStrategyType.FULL_LEAP_YEAR, false, null, null, null, null, false, null, null, null, false);

        LoanProduct product = mock(LoanProduct.class);
        lenient().when(product.getId()).thenReturn(1L);
        lenient().when(product.getName()).thenReturn("Rediscounted Product");
        lenient().when(product.getLoanProductRelatedDetail()).thenReturn(detail);
        lenient().when(product.getAccountingRule()).thenReturn(AccountingRuleType.CASH_BASED);
        lenient().when(product.isAccountingDisabled()).thenReturn(false);
        lenient().when(product.isRediscounted()).thenReturn(true);
        lenient().when(product.getRediscountFundingRate()).thenReturn(fundingRate);
        lenient().when(product.isRediscountSimultaneousByDefault()).thenReturn(true);
        lenient().when(product.isMultiDisburseLoan()).thenReturn(false);
        lenient().when(product.isLinkedToFloatingInterestRate()).thenReturn(false);

        Client client = mock(Client.class);
        lenient().when(client.getOffice()).thenReturn(headOffice);
        lenient().when(client.getDisplayName()).thenReturn("Ex-Employee Client " + loanId);

        Fund fund = mock(Fund.class);
        lenient().when(fund.getId()).thenReturn(2L);
        lenient().when(fund.getName()).thenReturn("Fondo Aportaciones");

        Loan loan = Loan.newIndividualLoanApplication("LN-" + loanId, client, AccountType.INDIVIDUAL, product, fund, null, null,
                new InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor(mock(ExternalIdFactory.class),
                        mock(LoanChargeValidator.class), loanBalanceService),
                detail, Set.of(), Set.of(), null, List.of(), null, false, false, null, List.of(), null, ExternalId.empty(),
                mock(LoanApplicationTerms.class), false, DISBURSEMENT_DATE, false);
        ReflectionTestUtils.setField(loan, "id", loanId);
        ReflectionTestUtils.setField(loan, "loanStatus", LoanStatus.ACTIVE);
        ReflectionTestUtils.setField(loan, "termFrequency", numberOfRepayments);
        ReflectionTestUtils.setField(loan, "termPeriodFrequencyType", PeriodFrequencyType.MONTHS);
        ReflectionTestUtils.setField(loan, "repaymentStartDateType", RepaymentStartDateType.DISBURSEMENT_DATE);
        ReflectionTestUtils.setField(loan, "expectedDisbursementDate", DISBURSEMENT_DATE);
        ReflectionTestUtils.setField(loan, "actualDisbursementDate", DISBURSEMENT_DATE);
        ReflectionTestUtils.setField(loan, "expectedFirstRepaymentOnDate", LocalDate.of(2026, 2, 1));
        ReflectionTestUtils.setField(loan, "approvedPrincipal", principal);
        ReflectionTestUtils.setField(loan, "netDisbursalAmount", principal);
        ReflectionTestUtils.setField(loan, "summary", mock(LoanSummary.class));
        ReflectionTestUtils.setField(loan, "loanTermVariations", new ArrayList<LoanTermVariations>());
        loan.setRediscounted(true);
        loan.setRediscountFundingRate(fundingRate);
        ReflectionTestUtils.setField(loan, "repaymentScheduleInstallments", new ArrayList<LoanRepaymentScheduleInstallment>());
        return loan;
    }

    private void assignIds(final LoanRediscountObligation ob) {
        if (ob.getId() == null) {
            ReflectionTestUtils.setField(ob, "id", idSeq.incrementAndGet());
        }
        for (LoanRediscountInstallment inst : ob.getInstallments()) {
            if (inst.getId() == null) {
                ReflectionTestUtils.setField(inst, "id", idSeq.incrementAndGet());
            }
        }
    }

    private JsonCommand jsonCmd(final String json) {
        JsonElement parsed = fromJsonHelper.parse(json);
        return JsonCommand.from(json, parsed, fromJsonHelper, "LOANREDISCOUNT", null, null, null, null, null, null, null, null, null, null,
                null, null, null);
    }
}
