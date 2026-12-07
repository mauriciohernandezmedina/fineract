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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.gson.JsonElement;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.fineract.accounting.closure.domain.GLClosure;
import org.apache.fineract.accounting.common.AccountingConstants.CashAccountsForLoan;
import org.apache.fineract.accounting.common.AccountingRuleType;
import org.apache.fineract.accounting.glaccount.domain.GLAccount;
import org.apache.fineract.accounting.glaccount.domain.GLAccountType;
import org.apache.fineract.accounting.glaccount.domain.GLAccountUsage;
import org.apache.fineract.accounting.journalentry.domain.JournalEntry;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryRepository;
import org.apache.fineract.accounting.journalentry.domain.JournalEntryType;
import org.apache.fineract.accounting.journalentry.service.AccountingProcessorHelper;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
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
import org.apache.fineract.portfolio.PortfolioProductType;
import org.apache.fineract.portfolio.accountdetails.domain.AccountType;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.common.domain.DaysInMonthType;
import org.apache.fineract.portfolio.common.domain.DaysInYearCustomStrategyType;
import org.apache.fineract.portfolio.common.domain.DaysInYearType;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.fund.domain.Fund;
import org.apache.fineract.portfolio.loanaccount.data.HolidayDetailDTO;
import org.apache.fineract.portfolio.loanaccount.data.ScheduleGeneratorDTO;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanChargeOffBehaviour;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleTransactionProcessorFactory;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanStatus;
import org.apache.fineract.portfolio.loanaccount.domain.LoanSummary;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.domain.transactionprocessor.impl.InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.CumulativeDecliningBalanceInterestLoanScheduleGenerator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.DefaultPaymentPeriodsInOneYearCalculator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.DefaultScheduledDateGenerator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanApplicationTerms;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleGeneratorFactory;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleProcessingType;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleType;
import org.apache.fineract.portfolio.loanaccount.mapper.LoanTermVariationsMapper;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchPayResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchRateChangeResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountActivationMode;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallmentRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationStatus;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransaction;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountAccountingService;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountScheduleCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountWritePlatformServiceImpl;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanChargeValidator;
import org.apache.fineract.portfolio.loanaccount.service.ILoanUtilService;
import org.apache.fineract.portfolio.loanaccount.service.LoanBalanceService;
import org.apache.fineract.portfolio.loanaccount.service.ReprocessLoanTransactionsService;
import org.apache.fineract.portfolio.loanaccount.service.schedule.LoanScheduleComponent;
import org.apache.fineract.portfolio.loanproduct.domain.AmortizationMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestMethod;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProduct;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.apache.fineract.portfolio.loanproduct.domain.RepaymentStartDateType;
import org.apache.fineract.portfolio.paymentdetail.domain.PaymentDetail;
import org.apache.fineract.portfolio.paymentdetail.service.PaymentDetailWritePlatformService;
import org.apache.fineract.portfolio.paymenttype.domain.PaymentType;
import org.apache.fineract.useradministration.domain.AppUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LoanRediscountScheduleAndOperationsTest {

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

    private FromJsonHelper fromJsonHelper;
    private LoanRediscountScheduleCalculator scheduleCalculator;
    private LoanRediscountAccountingService accountingService;
    private LoanScheduleComponent loanScheduleComponent;
    private LoanRediscountWritePlatformServiceImpl service;

    private List<JournalEntry> postedJournalEntries;
    private Map<Long, LoanRediscountObligation> storedObligationsByLoanId;
    private List<LoanRediscountRateHistory> storedRateHistory;
    private AtomicLong idSeq;
    private Office headOffice;
    private GLAccount fundSourceGl;
    private GLAccount liabilityGl;
    private GLAccount interestExpenseGl;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 2, 1))));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        fromJsonHelper = new FromJsonHelper();
        scheduleCalculator = new LoanRediscountScheduleCalculator();
        accountingService = new LoanRediscountAccountingService(accountingProcessorHelper, journalEntryRepository);
        loanScheduleComponent = new LoanScheduleComponent(loanBalanceService);
        service = new LoanRediscountWritePlatformServiceImpl(context, fromJsonHelper, loanRepositoryWrapper, obligationRepository,
                installmentRepository, transactionRepository, rateHistoryRepository, scheduleCalculator, accountingService,
                paymentDetailWritePlatformService, loanUtilService, new LoanTermVariationsMapper(), loanScheduleFactory,
                transactionProcessorFactory, loanScheduleComponent, reprocessLoanTransactionsService);

        postedJournalEntries = new ArrayList<>();
        storedObligationsByLoanId = new HashMap<>();
        storedRateHistory = new ArrayList<>();
        idSeq = new AtomicLong(100L);

        headOffice = Office.headOffice("Main", DISBURSEMENT_DATE, null);
        ReflectionTestUtils.setField(headOffice, "id", 1L);

        fundSourceGl = new GLAccount();
        ReflectionTestUtils.setField(fundSourceGl, "id", 10L);
        ReflectionTestUtils.setField(fundSourceGl, "type", GLAccountType.ASSET.getValue());
        ReflectionTestUtils.setField(fundSourceGl, "usage", GLAccountUsage.DETAIL.getValue());

        liabilityGl = new GLAccount();
        ReflectionTestUtils.setField(liabilityGl, "id", 28L);
        ReflectionTestUtils.setField(liabilityGl, "type", GLAccountType.LIABILITY.getValue());
        ReflectionTestUtils.setField(liabilityGl, "usage", GLAccountUsage.DETAIL.getValue());

        interestExpenseGl = new GLAccount();
        ReflectionTestUtils.setField(interestExpenseGl, "id", 29L);
        ReflectionTestUtils.setField(interestExpenseGl, "type", GLAccountType.EXPENSE.getValue());
        ReflectionTestUtils.setField(interestExpenseGl, "usage", GLAccountUsage.DETAIL.getValue());

        AppUser user = mock(AppUser.class);
        lenient().when(user.getId()).thenReturn(1L);
        lenient().when(context.getAuthenticatedUserIfPresent()).thenReturn(user);

        lenient().when(accountingProcessorHelper.getLatestClosureByBranch(1L)).thenReturn(mock(GLClosure.class));
        lenient().when(accountingProcessorHelper.getLinkedGLAccountForLoanProduct(anyLong(), eq(CashAccountsForLoan.FUND_SOURCE.getValue()),
                any())).thenReturn(fundSourceGl);
        lenient().when(accountingProcessorHelper.getLinkedGLAccountForLoanProduct(anyLong(),
                eq(CashAccountsForLoan.REDISCOUNT_LIABILITY.getValue()), any())).thenReturn(liabilityGl);
        lenient().when(accountingProcessorHelper.getLinkedGLAccountForLoanProduct(anyLong(),
                eq(CashAccountsForLoan.REDISCOUNT_INTEREST_EXPENSE.getValue()), any())).thenReturn(interestExpenseGl);

        lenient().when(journalEntryRepository.saveAndFlush(any(JournalEntry.class))).thenAnswer(inv -> {
            JournalEntry je = inv.getArgument(0);
            if (je.getId() == null) {
                ReflectionTestUtils.setField(je, "id", idSeq.incrementAndGet());
            }
            if (!postedJournalEntries.contains(je)) {
                postedJournalEntries.add(je);
            }
            return je;
        });

        lenient().when(journalEntryRepository.findJournalEntries(any(), eq(PortfolioProductType.LOAN.getValue()))).thenAnswer(inv -> {
            String txId = inv.getArgument(0);
            return postedJournalEntries.stream().filter(e -> txId.equals(e.getTransactionId()) && !e.isReversed()).toList();
        });

        lenient().when(obligationRepository.save(any(LoanRediscountObligation.class))).thenAnswer(inv -> {
            LoanRediscountObligation ob = inv.getArgument(0);
            assignIds(ob);
            storedObligationsByLoanId.put(ob.getLoan().getId(), ob);
            return ob;
        });
        lenient().when(obligationRepository.findByLoanId(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(storedObligationsByLoanId.get(inv.getArgument(0))));

        lenient().when(transactionRepository.saveAndFlush(any(LoanRediscountTransaction.class))).thenAnswer(inv -> {
            LoanRediscountTransaction tx = inv.getArgument(0);
            if (tx.getId() == null) {
                ReflectionTestUtils.setField(tx, "id", idSeq.incrementAndGet());
            }
            return tx;
        });
        lenient().when(transactionRepository.findByObligationIdOrderByTransactionDateAscIdAsc(anyLong())).thenAnswer(inv -> {
            Long obId = inv.getArgument(0);
            return storedObligationsByLoanId.values().stream().filter(o -> obId.equals(o.getId()))
                    .flatMap(o -> o.getTransactions().stream()).toList();
        });
        lenient().when(transactionRepository.existsByObligationIdAndTransactionTypeEnumInAndReversedFalse(anyLong(), any()))
                .thenAnswer(inv -> {
                    Long obId = inv.getArgument(0);
                    Collection<Integer> types = inv.getArgument(1);
                    return storedObligationsByLoanId.values().stream().filter(o -> obId.equals(o.getId()))
                            .flatMap(o -> o.getTransactions().stream())
                            .anyMatch(t -> t.isNotReversed() && types.contains(t.getTransactionTypeEnum()));
                });

        lenient().when(rateHistoryRepository.save(any(LoanRediscountRateHistory.class))).thenAnswer(inv -> {
            LoanRediscountRateHistory rh = inv.getArgument(0);
            if (rh.getId() == null) {
                ReflectionTestUtils.setField(rh, "id", idSeq.incrementAndGet());
            }
            storedRateHistory.add(rh);
            return rh;
        });
        lenient().when(rateHistoryRepository.findByLoanIdOrderByEffectiveFromDateAscIdAsc(anyLong())).thenAnswer(inv -> {
            Long loanId = inv.getArgument(0);
            return storedRateHistory.stream().filter(r -> loanId.equals(r.getLoanId())).toList();
        });
        lenient().doAnswer(inv -> {
            Long loanId = inv.getArgument(0);
            storedRateHistory.removeIf(r -> loanId.equals(r.getLoanId()));
            return null;
        }).when(rateHistoryRepository).deleteByLoanId(anyLong());

        lenient().when(paymentDetailWritePlatformService.createAndPersistPaymentDetail(any(), any())).thenAnswer(inv -> {
            PaymentType pt = new PaymentType("Wire", "Bank wire", false, 1L, null, false);
            ReflectionTestUtils.setField(pt, "id", 5L);
            return PaymentDetail.instance(pt, null, null, null, null, null);
        });
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void shouldGenerateFrenchLevelInstallmentMirrorScheduleAndMatchExactBenchmark() {
        // Exact benchmark: $10,000.00, 7.0% annual funding rate, 12 monthly installments
        Loan loan12m = buildRediscountedLoan(1L, new BigDecimal("10000.00"), new BigDecimal("9.500000"), new BigDecimal("7.000000"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, 12, DaysInYearType.DAYS_365,
                false);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(1L, true)).thenReturn(loan12m);

        // Even if false is passed, disbursement must ALWAYS create ACTIVE / SIMULTANEOUS obligation
        service.createObligationOnDisbursement(loan12m, DISBURSEMENT_DATE, false);

        LoanRediscountObligation obligation = storedObligationsByLoanId.get(1L);
        assertNotNull(obligation);
        assertEquals(LoanRediscountObligationStatus.ACTIVE, obligation.getStatus());
        assertEquals(LoanRediscountActivationMode.SIMULTANEOUS, obligation.getActivationMode());
        assertEquals(DISBURSEMENT_DATE, obligation.getActivatedOnDate());
        assertEquals(0, new BigDecimal("10000.00").compareTo(obligation.getPrincipalAmount()));
        assertEquals(12, obligation.getInstallments().size());

        // Benchmark: PMT = 865.27, Inst 1 = 806.94 principal + 58.33 interest = 865.27
        LoanRediscountInstallment inst1 = obligation.getInstallments().get(0);
        assertEquals(0, new BigDecimal("806.94").compareTo(inst1.getPrincipalAmount()));
        assertEquals(0, new BigDecimal("58.33").compareTo(inst1.getInterestCharged()));
        assertEquals(0, new BigDecimal("865.27").compareTo(inst1.getTotalDue()));

        // Installments 1..11 all have exact level PMT = 865.27
        for (int i = 0; i < 11; i++) {
            assertEquals(0, new BigDecimal("865.27").compareTo(obligation.getInstallments().get(i).getTotalDue()),
                    "Installment " + (i + 1) + " should equal PMT 865.27");
        }

        // Exact cent conservation: sum(principal) == 10000.00
        BigDecimal totalPrincipal = obligation.getInstallments().stream().map(LoanRediscountInstallment::getPrincipalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, new BigDecimal("10000.00").compareTo(totalPrincipal));

        // Zero-rate boundary handled gracefully (P / N)
        assertEquals(0, new BigDecimal("250.00")
                .compareTo(scheduleCalculator.calculateLevelPayment(new BigDecimal("1000.00"), BigDecimal.ZERO, 4, 2)));

        // Also verify DAILY / 360 day-count helper
        BigDecimal daily360Interest = scheduleCalculator.calculateInstallmentInterest(
                buildRediscountedLoan(99L, new BigDecimal("1000.00"), new BigDecimal("9.5"), new BigDecimal("7.0"),
                        InterestCalculationPeriodMethod.DAILY, PeriodFrequencyType.DAYS, 30, 4, DaysInYearType.DAYS_360, false),
                new BigDecimal("1000.00"), new BigDecimal("7.000000"), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertEquals(0, new BigDecimal("5.83").compareTo(daily360Interest));

        // Pay installment 1 immediately (no manual activate step required)
        Long inst1Id = inst1.getId();
        CommandProcessingResult payResult = service.payInstallments(1L,
                jsonCmd("{\"transactionDate\":\"2026-02-01\",\"installmentIds\":[" + inst1Id + "],\"paymentTypeId\":5}"));
        assertDoubleEntryBalancedForTx("RD" + payResult.getSubResourceId());
        assertEquals(0, new BigDecimal("9193.06").compareTo(obligation.getPrincipalOutstanding()));
        assertTrue(inst1.isObligationsMet());
    }

    @Test
    void shouldRecalculateMirrorScheduleOnPrepaymentStrategies() {
        // 1. REDUCE_TERM on 12m $10,000 @ 7.0% (PMT = 865.27) + undo idempotency
        Loan loanTerm = buildRediscountedLoan(10L, new BigDecimal("10000.00"), new BigDecimal("9.500000"), new BigDecimal("7.000000"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, 12, DaysInYearType.DAYS_365,
                false);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(10L, true)).thenReturn(loanTerm);
        service.createObligationOnDisbursement(loanTerm, DISBURSEMENT_DATE, true);

        LoanRediscountObligation obTerm = storedObligationsByLoanId.get(10L);
        Long inst1Id = obTerm.getInstallments().get(0).getId();
        CommandProcessingResult pay1 = service.payInstallments(10L,
                jsonCmd("{\"transactionDate\":\"2026-02-01\",\"installmentIds\":[" + inst1Id + "],\"paymentTypeId\":5}"));
        assertEquals(0, new BigDecimal("9193.06").compareTo(obTerm.getPrincipalOutstanding()));

        // Prepay 3000.00 with REDUCE_TERM -> keeps PMT = 865.27, amortizes faster, closes trailing installments
        CommandProcessingResult prepayTerm = service.prepayObligation(10L, jsonCmd(
                "{\"transactionDate\":\"2026-02-05\",\"principalAmount\":3000.00,\"recalculationStrategy\":\"REDUCE_TERM\",\"paymentTypeId\":5}"));

        assertEquals(0, new BigDecimal("6193.06").compareTo(obTerm.getPrincipalOutstanding()));
        BigDecimal sumTermOut = obTerm.getInstallments().stream().map(LoanRediscountInstallment::getPrincipalOutstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, new BigDecimal("6193.06").compareTo(sumTermOut));

        // Active installments 2..8 keep exact PMT = 865.27; trailing installments 10..12 are closed
        for (int i = 1; i <= 7; i++) {
            assertFalse(obTerm.getInstallments().get(i).isObligationsMet());
            assertEquals(0, new BigDecimal("865.27").compareTo(obTerm.getInstallments().get(i).getTotalDue()),
                    "Installment " + (i + 1) + " should preserve PMT 865.27 under REDUCE_TERM");
        }
        assertFalse(obTerm.getInstallments().get(8).isObligationsMet());
        assertTrue(obTerm.getInstallments().get(9).isObligationsMet());
        assertTrue(obTerm.getInstallments().get(10).isObligationsMet());
        assertTrue(obTerm.getInstallments().get(11).isObligationsMet());
        assertEquals(0, BigDecimal.ZERO.compareTo(obTerm.getInstallments().get(11).getPrincipalOutstanding()));
        assertDoubleEntryBalancedForTx("RD" + prepayTerm.getSubResourceId());

        // LIFO enforcement: cannot undo pay1 while prepayTerm is active
        assertThrows(GeneralPlatformDomainRuleException.class, () -> service.undoTransaction(10L, pay1.getSubResourceId()));

        // Undo prepayTerm -> restores exact pre-prepayment PMT schedule & reverses RD<id> entries
        service.undoTransaction(10L, prepayTerm.getSubResourceId());
        assertDoubleEntryBalancedForTx("RDR" + prepayTerm.getSubResourceId());
        assertEquals(0, new BigDecimal("9193.06").compareTo(obTerm.getPrincipalOutstanding()));
        assertFalse(obTerm.getInstallments().get(11).isObligationsMet());
        assertEquals(0, new BigDecimal("865.27").compareTo(obTerm.getInstallments().get(1).getTotalDue()));

        // Undo pay1 -> restores initial 10000.00 outstanding
        service.undoTransaction(10L, pay1.getSubResourceId());
        assertDoubleEntryBalancedForTx("RDR" + pay1.getSubResourceId());
        assertEquals(0, new BigDecimal("10000.00").compareTo(obTerm.getPrincipalOutstanding()));
        assertFalse(obTerm.getInstallments().get(0).isObligationsMet());

        // 2. REDUCE_INSTALLMENT with odd/periodic amount (333.33) -> new lower fixed PMT & exact cent conservation
        Loan loanInst = buildRediscountedLoan(11L, new BigDecimal("10000.00"), new BigDecimal("9.500000"), new BigDecimal("7.000000"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, 12, DaysInYearType.DAYS_365,
                false);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(11L, true)).thenReturn(loanInst);
        service.createObligationOnDisbursement(loanInst, DISBURSEMENT_DATE, true);
        LoanRediscountObligation obInst = storedObligationsByLoanId.get(11L);

        service.prepayObligation(11L, jsonCmd(
                "{\"transactionDate\":\"2026-01-15\",\"principalAmount\":333.33,\"recalculationStrategy\":\"REDUCE_INSTALLMENT\",\"paymentTypeId\":5}"));
        assertEquals(0, new BigDecimal("9666.67").compareTo(obInst.getPrincipalOutstanding()));
        BigDecimal sumOut = obInst.getInstallments().stream().map(LoanRediscountInstallment::getPrincipalOutstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, new BigDecimal("9666.67").compareTo(sumOut));

        BigDecimal expectedLowerPmt = scheduleCalculator.calculateLevelPayment(new BigDecimal("9666.67"),
                scheduleCalculator.calculatePeriodicRate(loanInst, new BigDecimal("7.000000")), 12, 2);
        assertTrue(expectedLowerPmt.compareTo(new BigDecimal("865.27")) < 0);
        for (int i = 0; i < 11; i++) {
            assertEquals(0, expectedLowerPmt.compareTo(obInst.getInstallments().get(i).getTotalDue()),
                    "Installment " + (i + 1) + " should equal new reduced PMT " + expectedLowerPmt);
        }

        // 3. SYNC_CLIENT_SCHEDULE
        Loan loanSync = buildRediscountedLoan(12L, new BigDecimal("1000.00"), new BigDecimal("9.500000"), new BigDecimal("7.000000"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, 4, DaysInYearType.DAYS_365, false);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(12L, true)).thenReturn(loanSync);
        service.createObligationOnDisbursement(loanSync, DISBURSEMENT_DATE, true);
        // Simulate client loan prepayment of 300.00: inst1 (300) paid, remaining unpaid client installments = 250, 250,
        // 200 (= 700)
        LoanRepaymentScheduleInstallment clientInst1 = loanSync.getRepaymentScheduleInstallments().get(0);
        clientInst1.setPrincipal(new BigDecimal("300.00"));
        clientInst1.setPrincipalCompleted(new BigDecimal("300.00"));
        clientInst1.setInterestPaid(clientInst1.getInterestCharged(USD).getAmount());
        ReflectionTestUtils.setField(clientInst1, "obligationsMet", true);
        loanSync.getRepaymentScheduleInstallments().get(1).setPrincipal(new BigDecimal("250.00"));
        loanSync.getRepaymentScheduleInstallments().get(2).setPrincipal(new BigDecimal("250.00"));
        loanSync.getRepaymentScheduleInstallments().get(3).setPrincipal(new BigDecimal("200.00"));
        LoanRediscountObligation obSync = storedObligationsByLoanId.get(12L);

        service.prepayObligation(12L, jsonCmd(
                "{\"transactionDate\":\"2026-01-15\",\"principalAmount\":300.00,\"recalculationStrategy\":\"SYNC_CLIENT_SCHEDULE\",\"paymentTypeId\":5}"));
        assertEquals(0, new BigDecimal("700.00").compareTo(obSync.getPrincipalOutstanding()));
        assertEquals(0, new BigDecimal("250.00").compareTo(obSync.getInstallments().get(0).getPrincipalOutstanding()));
        assertEquals(0, new BigDecimal("200.00").compareTo(obSync.getInstallments().get(2).getPrincipalOutstanding()));
        assertEquals(0, new BigDecimal("0.00").compareTo(obSync.getInstallments().get(3).getPrincipalOutstanding()));

        // Full remaining prepayment -> closes obligation, then undo reopens to ACTIVE
        CommandProcessingResult closePrepay = service.prepayObligation(12L, jsonCmd(
                "{\"transactionDate\":\"2026-01-20\",\"principalAmount\":700.00,\"interestAmount\":0.00,\"recalculationStrategy\":\"REDUCE_TERM\",\"paymentTypeId\":5}"));
        assertEquals(LoanRediscountObligationStatus.CLOSED, obSync.getStatus());
        service.undoTransaction(12L, closePrepay.getSubResourceId());
        assertEquals(LoanRediscountObligationStatus.ACTIVE, obSync.getStatus());
        assertEquals(0, new BigDecimal("700.00").compareTo(obSync.getPrincipalOutstanding()));
    }

    @Test
    void shouldApplyRateChangeModesAndEnforceNegativeDomainValidations() {
        // Setup real CumulativeDecliningBalanceInterestLoanScheduleGenerator for passToClient = true
        CurrencyData usdData = new CurrencyData("USD", "US Dollar", 2, 1, "$", "USD");
        CurrencyMapper currencyMapper = mock(CurrencyMapper.class);
        when(currencyMapper.map(any(MonetaryCurrency.class))).thenReturn(usdData);
        CumulativeDecliningBalanceInterestLoanScheduleGenerator realGenerator = new CumulativeDecliningBalanceInterestLoanScheduleGenerator(
                new DefaultScheduledDateGenerator(), new DefaultPaymentPeriodsInOneYearCalculator(), mock(LoanTransactionRepository.class),
                currencyMapper);
        when(loanScheduleFactory.create(LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE)).thenReturn(realGenerator);
        when(transactionProcessorFactory.determineProcessor(any()))
                .thenReturn(new InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor(mock(ExternalIdFactory.class),
                        mock(LoanChargeValidator.class), loanBalanceService));

        Loan loan = buildRediscountedLoan(20L, new BigDecimal("1000.00"), new BigDecimal("9.500000"), new BigDecimal("7.000000"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, DaysInYearType.DAYS_365, false);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(20L, true)).thenReturn(loan);
        when(loanRepositoryWrapper.saveAndFlush(loan)).thenReturn(loan);

        ScheduleGeneratorDTO dto = new ScheduleGeneratorDTO(loanScheduleFactory, usdData, LocalDate.of(2026, 2, 1),
                new HolidayDetailDTO(false, List.<Holiday>of(), createWorkingDays()), null, null, LocalDate.of(2026, 3, 1), null, 0L, null,
                null, null, false, 30, false, false, false, false, false);
        when(loanUtilService.buildScheduleGeneratorDTO(eq(loan), any())).thenReturn(dto);

        service.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);
        LoanRediscountObligation ob = storedObligationsByLoanId.get(20L);

        // Negative validation 1: rate <= 0 rejected
        assertThrows(GeneralPlatformDomainRuleException.class, () -> service.changeRate(20L,
                jsonCmd("{\"effectiveFromDate\":\"2026-03-01\",\"newFundingAnnualRate\":0,\"passToClient\":false}")));

        // Negative validation 2: passToClient = false and newFundingAnnualRate > clientRate (9.5%) rejected
        assertThrows(GeneralPlatformDomainRuleException.class, () -> service.changeRate(20L,
                jsonCmd("{\"effectiveFromDate\":\"2026-03-01\",\"newFundingAnnualRate\":10.0,\"passToClient\":false}")));

        // passToClient = false -> 7.0% -> 8.0% from installment 3 (2026-03-01); client loan untouched
        BigDecimal inst3ClientInterestBefore = loan.getRepaymentScheduleInstallments().get(2).getInterestCharged(USD).getAmount();
        BigDecimal remainingPrincipalFromInst3 = ob.getInstallments().get(2).getPrincipalOutstanding()
                .add(ob.getInstallments().get(3).getPrincipalOutstanding());
        service.changeRate(20L, jsonCmd("{\"effectiveFromDate\":\"2026-03-01\",\"newFundingAnnualRate\":8.000000,\"passToClient\":false}"));
        assertEquals(0,
                inst3ClientInterestBefore.compareTo(loan.getRepaymentScheduleInstallments().get(2).getInterestCharged(USD).getAmount()));
        assertEquals(0, new BigDecimal("7.000000").compareTo(ob.getInstallments().get(1).getFundingAnnualRate()));
        assertEquals(0, new BigDecimal("8.000000").compareTo(ob.getInstallments().get(2).getFundingAnnualRate()));
        BigDecimal expectedPmtAt8 = scheduleCalculator.calculateLevelPayment(remainingPrincipalFromInst3,
                scheduleCalculator.calculatePeriodicRate(loan, new BigDecimal("8.000000")), 2, 2);
        assertEquals(0, expectedPmtAt8.compareTo(ob.getInstallments().get(2).getTotalDue()));
        // Exact cent conservation across all 4 installments
        BigDecimal totalPrincipalAfter8 = ob.getInstallments().stream().map(LoanRediscountInstallment::getPrincipalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, new BigDecimal("1000.00").compareTo(totalPrincipalAfter8));

        // passToClient = true -> 8.0% -> 8.5% from installment 3; margin (9.5 - 8.0 = 1.5) preserved -> newClientRate =
        // 10.0%
        service.changeRate(20L, jsonCmd("{\"effectiveFromDate\":\"2026-03-01\",\"newFundingAnnualRate\":8.500000,\"passToClient\":true}"));
        assertEquals(0, new BigDecimal("8.500000").compareTo(ob.getCurrentFundingRate()));
        assertEquals(0, new BigDecimal("8.500000").compareTo(loan.getRediscountFundingRate()));
        assertEquals(3, storedRateHistory.size());
        assertEquals(0, new BigDecimal("10.000000").compareTo(storedRateHistory.get(2).getClientAnnualRate()));
        BigDecimal expectedPmtAt85 = scheduleCalculator.calculateLevelPayment(remainingPrincipalFromInst3,
                scheduleCalculator.calculatePeriodicRate(loan, new BigDecimal("8.500000")), 2, 2);
        assertEquals(0, expectedPmtAt85.compareTo(ob.getInstallments().get(2).getTotalDue()));
        BigDecimal totalPrincipalAfter85 = ob.getInstallments().stream().map(LoanRediscountInstallment::getPrincipalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, new BigDecimal("1000.00").compareTo(totalPrincipalAfter85));
        // Installments 1-2 retained at old client rate; installments 3-4 regenerated at 10.0%
        assertNotEquals(0,
                inst3ClientInterestBefore.compareTo(loan.getRepaymentScheduleInstallments().get(2).getInterestCharged(USD).getAmount()));
        assertTrue(loan.getLoanTermVariations().stream().anyMatch(v -> v.isActive() && v.getTermType().isInterestRateFromInstallment()
                && new BigDecimal("10.000000").compareTo(v.getTermValue()) == 0));

        // Pay installment 1 and verify undoLoanDisbursal is blocked
        Long inst1Id = ob.getInstallments().get(0).getId();
        service.payInstallments(20L,
                jsonCmd("{\"transactionDate\":\"2026-02-01\",\"installmentIds\":[" + inst1Id + "],\"paymentTypeId\":5}"));
        assertThrows(GeneralPlatformDomainRuleException.class, () -> service.validateCanUndoLoanDisbursal(loan));
        assertThrows(GeneralPlatformDomainRuleException.class, () -> service.handleUndoLoanDisbursal(loan));

        // Verify undoLoanDisbursal succeeds when no active payment/prepayment exists
        Loan loan21 = buildRediscountedLoan(21L, new BigDecimal("1000.00"), new BigDecimal("9.5"), new BigDecimal("7.0"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, 4, DaysInYearType.DAYS_365, false);
        service.createObligationOnDisbursement(loan21, DISBURSEMENT_DATE, true);
        LoanRediscountObligation ob21 = storedObligationsByLoanId.get(21L);
        service.handleUndoLoanDisbursal(loan21);
        verify(obligationRepository).delete(ob21);
    }

    @Test
    void shouldSupportBatchPayAndBatchRateChange() {
        Loan loan30 = buildRediscountedLoan(30L, new BigDecimal("1000.00"), new BigDecimal("9.5"), new BigDecimal("7.0"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, DaysInYearType.DAYS_365, false);
        Loan loan31 = buildRediscountedLoan(31L, new BigDecimal("2000.00"), new BigDecimal("9.5"), new BigDecimal("7.0"),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, PeriodFrequencyType.MONTHS, 1, DaysInYearType.DAYS_365, false);

        service.createObligationOnDisbursement(loan30, DISBURSEMENT_DATE, true);
        service.createObligationOnDisbursement(loan31, DISBURSEMENT_DATE, true);

        LoanRediscountObligation ob30 = storedObligationsByLoanId.get(30L);
        LoanRediscountObligation ob31 = storedObligationsByLoanId.get(31L);
        LoanRediscountInstallment inst30_1 = ob30.getInstallments().get(0);
        LoanRediscountInstallment inst31_1 = ob31.getInstallments().get(0);

        when(installmentRepository.findByIdIn(List.of(inst30_1.getId(), inst31_1.getId()))).thenReturn(List.of(inst30_1, inst31_1));

        RediscountBatchPayResultData batchPayResult = service
                .batchPayInstallments(jsonCmd("{\"transactionDate\":\"2026-02-01\",\"installmentIds\":[" + inst30_1.getId() + ","
                        + inst31_1.getId() + "],\"paymentTypeId\":5,\"referenceNumber\":\"LOT-01\"}"));

        BigDecimal expectedBatchPrincipal = inst30_1.getPrincipalAmount().add(inst31_1.getPrincipalAmount());
        assertEquals(2, batchPayResult.getObligationsCount());
        assertEquals(2, batchPayResult.getInstallmentsCount());
        assertEquals(0, expectedBatchPrincipal.compareTo(batchPayResult.getTotalPrincipalPaid()));
        // 1000 * 7% / 12 = 5.83; 2000 * 7% / 12 = 11.67 -> 17.50
        assertEquals(0, new BigDecimal("17.50").compareTo(batchPayResult.getTotalInterestPaid()));
        for (String jtxId : batchPayResult.getJournalTransactionIds()) {
            assertDoubleEntryBalancedForTx(jtxId);
        }

        when(obligationRepository.findFiltered(null, null,
                List.of(LoanRediscountObligationStatus.PENDING_ACTIVATION.getValue(), LoanRediscountObligationStatus.ACTIVE.getValue())))
                .thenReturn(List.of(ob30, ob31));

        RediscountBatchRateChangeResultData rateResult = service.batchChangeRate(
                jsonCmd("{\"effectiveFromDate\":\"2026-03-01\",\"newFundingAnnualRate\":6.500000,\"passToClient\":false}"));
        assertEquals(2, rateResult.getMatchedCount());
        assertEquals(2, rateResult.getUpdatedCount());
        assertEquals(0, rateResult.getSkippedCount());
        assertEquals(0, new BigDecimal("6.500000").compareTo(ob30.getCurrentFundingRate()));
        assertEquals(0, new BigDecimal("6.500000").compareTo(ob31.getCurrentFundingRate()));
    }

    @Test
    void shouldDispatchFindFilteredWithoutNullableJpqlParams() {
        LoanRediscountObligationRepository repo = mock(LoanRediscountObligationRepository.class);
        List<Integer> statuses = List.of(LoanRediscountObligationStatus.ACTIVE.getValue());
        when(repo.findFiltered(any(), any(), eq(statuses))).thenCallRealMethod();
        when(repo.findByStatuses(statuses)).thenReturn(List.of());
        when(repo.findByStatusesAndFundId(statuses, 2L)).thenReturn(List.of());
        when(repo.findByStatusesAndProductId(statuses, 5L)).thenReturn(List.of());
        when(repo.findByStatusesAndFundIdAndProductId(statuses, 2L, 5L)).thenReturn(List.of());

        repo.findFiltered(null, null, statuses);
        verify(repo).findByStatuses(statuses);

        repo.findFiltered(2L, null, statuses);
        verify(repo).findByStatusesAndFundId(statuses, 2L);

        repo.findFiltered(null, 5L, statuses);
        verify(repo).findByStatusesAndProductId(statuses, 5L);

        repo.findFiltered(2L, 5L, statuses);
        verify(repo).findByStatusesAndFundIdAndProductId(statuses, 2L, 5L);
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
        for (LoanRediscountTransaction tx : ob.getTransactions()) {
            if (tx.getId() == null) {
                ReflectionTestUtils.setField(tx, "id", idSeq.incrementAndGet());
            }
        }
    }

    private void assertDoubleEntryBalancedForTx(final String journalTxId) {
        List<JournalEntry> entries = postedJournalEntries.stream().filter(e -> journalTxId.equals(e.getTransactionId())).toList();
        assertFalse(entries.isEmpty(), "Expected journal entries for " + journalTxId);
        BigDecimal debits = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        for (JournalEntry je : entries) {
            assertTrue(je.getAmount().compareTo(BigDecimal.ZERO) > 0, "Zero-amount journal entry forbidden");
            if (JournalEntryType.DEBIT.getValue().equals(je.getType())) {
                debits = debits.add(je.getAmount());
            } else {
                credits = credits.add(je.getAmount());
            }
        }
        assertEquals(0, debits.compareTo(credits), "Double entry unbalanced for " + journalTxId);
    }

    private Loan buildRediscountedLoan(final Long loanId, final BigDecimal principal, final BigDecimal clientRate,
            final BigDecimal fundingRate, final InterestCalculationPeriodMethod calcMethod, final PeriodFrequencyType frequency,
            final int repayEvery, final DaysInYearType daysInYear, final boolean interestRecalc) {
        return buildRediscountedLoan(loanId, principal, clientRate, fundingRate, calcMethod, frequency, repayEvery, 4, daysInYear,
                interestRecalc);
    }

    private Loan buildRediscountedLoan(final Long loanId, final BigDecimal principal, final BigDecimal clientRate,
            final BigDecimal fundingRate, final InterestCalculationPeriodMethod calcMethod, final PeriodFrequencyType frequency,
            final int repayEvery, final int numberOfRepayments, final DaysInYearType daysInYear, final boolean interestRecalc) {
        LoanProductRelatedDetail detail = new LoanProductRelatedDetail(USD, principal, clientRate, PeriodFrequencyType.YEARS, clientRate,
                InterestMethod.DECLINING_BALANCE, calcMethod, false, repayEvery, frequency, numberOfRepayments, 0, 0, 0, 0,
                AmortizationMethod.EQUAL_PRINCIPAL, BigDecimal.ZERO, 0, DaysInMonthType.DAYS_30.getValue(), daysInYear.getValue(),
                interestRecalc, false, false, null, false, LoanScheduleType.CUMULATIVE, LoanScheduleProcessingType.HORIZONTAL, 0, false,
                List.of(), LoanChargeOffBehaviour.REGULAR, false, DaysInYearCustomStrategyType.FULL_LEAP_YEAR, false, null, null, null,
                null, false, null, null, null, false);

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
        lenient().when(client.getDisplayName()).thenReturn("Test Client");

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
        ReflectionTestUtils.setField(loan, "termPeriodFrequencyType", frequency);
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

        // Build equal-principal client installments
        BigDecimal perInst = principal.divide(BigDecimal.valueOf(numberOfRepayments), MathContext.DECIMAL64).setScale(2,
                MoneyHelper.getRoundingMode());
        BigDecimal running = principal;
        List<LoanRepaymentScheduleInstallment> installments = new ArrayList<>();
        for (int i = 1; i <= numberOfRepayments; i++) {
            LocalDate from = DISBURSEMENT_DATE.plusMonths(i - 1L);
            LocalDate due = DISBURSEMENT_DATE.plusMonths(i);
            BigDecimal instP = (i == numberOfRepayments) ? running : perInst;
            BigDecimal instI = scheduleCalculator.calculateInstallmentInterest(loan, running, clientRate, from, due);
            LoanRepaymentScheduleInstallment inst = new LoanRepaymentScheduleInstallment(loan, i, from, due, instP, instI, BigDecimal.ZERO,
                    BigDecimal.ZERO, false, Set.of());
            installments.add(inst);
            running = running.subtract(instP);
        }
        ReflectionTestUtils.setField(loan, "repaymentScheduleInstallments", installments);
        return loan;
    }

    private JsonCommand jsonCmd(final String json) {
        JsonElement parsed = fromJsonHelper.parse(json);
        return JsonCommand.from(json, parsed, fromJsonHelper, "LOANREDISCOUNT", null, null, null, null, null, null, null, null, null, null,
                null, null, null);
    }

    private WorkingDays createWorkingDays() {
        return new WorkingDays("FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,TU,WE,TH,FR,SA,SU", 1, false, false);
    }
}
