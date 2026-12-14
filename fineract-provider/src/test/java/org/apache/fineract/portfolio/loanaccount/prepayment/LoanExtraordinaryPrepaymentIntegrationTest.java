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
package org.apache.fineract.portfolio.loanaccount.prepayment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import org.apache.fineract.infrastructure.event.business.service.BusinessEventNotifierService;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.holiday.domain.Holiday;
import org.apache.fineract.organisation.monetary.data.CurrencyData;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.monetary.mapper.CurrencyMapper;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.organisation.workingdays.domain.WorkingDays;
import org.apache.fineract.portfolio.accountdetails.domain.AccountType;
import org.apache.fineract.portfolio.charge.domain.Charge;
import org.apache.fineract.portfolio.charge.domain.ChargeCalculationType;
import org.apache.fineract.portfolio.charge.domain.ChargePaymentMode;
import org.apache.fineract.portfolio.charge.domain.ChargeTimeType;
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
import org.apache.fineract.portfolio.loanaccount.domain.LoanAccountDomainService;
import org.apache.fineract.portfolio.loanaccount.domain.LoanCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanChargeOffBehaviour;
import org.apache.fineract.portfolio.loanaccount.domain.LoanInstallmentCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanOverdueInstallmentCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleTransactionProcessorFactory;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanStatus;
import org.apache.fineract.portfolio.loanaccount.domain.LoanSummary;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransaction;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionToRepaymentScheduleMapping;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionType;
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
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepayment;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepaymentRepository;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepaymentStrategy;
import org.apache.fineract.portfolio.loanaccount.prepayment.service.LoanExtraordinaryPrepaymentService;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallmentRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransaction;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountAccountingService;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountInterestSplitCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountInterestSplitCalculator.InterestSplit;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountScheduleCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountWritePlatformServiceImpl;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanChargeValidator;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanTransactionValidator;
import org.apache.fineract.portfolio.loanaccount.service.ILoanUtilService;
import org.apache.fineract.portfolio.loanaccount.service.LoanAccrualsProcessingService;
import org.apache.fineract.portfolio.loanaccount.service.LoanAssembler;
import org.apache.fineract.portfolio.loanaccount.service.LoanBalanceService;
import org.apache.fineract.portfolio.loanaccount.service.LoanChargeService;
import org.apache.fineract.portfolio.loanaccount.service.LoanUtilService;
import org.apache.fineract.portfolio.loanaccount.service.LoanWritePlatformServiceJpaRepositoryImpl;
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
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LoanExtraordinaryPrepaymentIntegrationTest {

    private static final MonetaryCurrency USD = new MonetaryCurrency("USD", 2, null);
    private static final CurrencyData USD_DATA = new CurrencyData("USD", "US Dollar", 2, 1, "$", "USD");
    private static final LocalDate DISBURSEMENT_DATE = LocalDate.of(2026, 1, 1);

    @Mock
    private LoanExtraordinaryPrepaymentRepository prepaymentRepository;
    @Mock
    private LoanRediscountRateHistoryRepository rateHistoryRepository;
    @Mock
    private LoanRediscountObligationRepository obligationRepository;
    @Mock
    private LoanRediscountInstallmentRepository rediscountInstallmentRepository;
    @Mock
    private LoanRediscountTransactionRepository rediscountTransactionRepository;
    @Mock
    private ReprocessLoanTransactionsService reprocessLoanTransactionsService;
    @Mock
    private LoanBalanceService loanBalanceService;
    @Mock
    private LoanChargeService loanChargeService;
    @Mock
    private PlatformSecurityContext securityContext;
    @Mock
    private LoanRepositoryWrapper loanRepositoryWrapper;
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
    private LoanScheduleHistoryWritePlatformService loanScheduleHistoryWritePlatformService;
    @Mock
    private LoanRepaymentScheduleHistoryRepository loanRepaymentScheduleHistoryRepository;
    @Mock
    private LoanAccrualsProcessingService loanAccrualsProcessingService;
    @Mock
    private PaymentTypeReadService paymentTypeReadService;

    private FromJsonHelper fromJsonHelper;
    private LoanRediscountScheduleCalculator scheduleCalculator;
    private LoanRediscountInterestSplitCalculator splitCalculator;
    private LoanExtraordinaryPrepaymentService prepaymentService;
    private LoanRediscountWritePlatformServiceImpl rediscountService;
    private CumulativeDecliningBalanceInterestLoanScheduleGenerator realGenerator;
    private Office headOffice;
    private final AtomicLong idSeq = new AtomicLong(1000L);

    private final Map<Long, LoanExtraordinaryPrepayment> inMemoryPrepaymentsByTxId = new HashMap<>();
    private final List<LoanRediscountRateHistory> inMemoryRateHistory = new ArrayList<>();
    private final Map<Long, LoanRediscountObligation> inMemoryObligationsByLoan = new HashMap<>();
    private final Map<Long, LoanRediscountObligation> inMemoryObligationsById = new HashMap<>();
    private final Map<Long, LoanRediscountTransaction> inMemoryRediscountTxns = new HashMap<>();

    private record ScheduleRow(int number, LocalDate fromDate, LocalDate dueDate, BigDecimal principal, BigDecimal interest) {
    }

    private record MirrorRow(int number, LocalDate fromDate, LocalDate dueDate, BigDecimal principal, BigDecimal interest) {
    }

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 3, 1))));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        fromJsonHelper = new FromJsonHelper();
        scheduleCalculator = new LoanRediscountScheduleCalculator();
        splitCalculator = new LoanRediscountInterestSplitCalculator();
        headOffice = Office.headOffice("Main Office", DISBURSEMENT_DATE, null);

        inMemoryPrepaymentsByTxId.clear();
        inMemoryRateHistory.clear();
        inMemoryObligationsByLoan.clear();
        inMemoryObligationsById.clear();
        inMemoryRediscountTxns.clear();

        // Wire in-memory prepayment repository
        lenient().when(prepaymentRepository.save(any(LoanExtraordinaryPrepayment.class))).thenAnswer(inv -> {
            final LoanExtraordinaryPrepayment p = inv.getArgument(0);
            if (p.getId() == null) {
                ReflectionTestUtils.setField(p, "id", idSeq.incrementAndGet());
            }
            inMemoryPrepaymentsByTxId.put(p.getLoanTransactionId(), p);
            return p;
        });
        lenient().when(prepaymentRepository.findByLoanTransactionId(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(inMemoryPrepaymentsByTxId.get(inv.getArgument(0))));
        lenient().when(prepaymentRepository.existsByLoanTransactionId(anyLong()))
                .thenAnswer(inv -> inMemoryPrepaymentsByTxId.containsKey(inv.getArgument(0)));
        lenient().when(prepaymentRepository.findByLoanIdAndReversedFalseOrderByTransactionDateDescIdDesc(anyLong())).thenAnswer(inv -> {
            final Long loanId = inv.getArgument(0);
            return inMemoryPrepaymentsByTxId.values().stream().filter(p -> loanId.equals(p.getLoanId()) && !p.isReversed())
                    .sorted((a, b) -> {
                        int cmp = b.getTransactionDate().compareTo(a.getTransactionDate());
                        return cmp != 0 ? cmp : b.getId().compareTo(a.getId());
                    }).toList();
        });
        lenient().when(prepaymentRepository.existsActiveAfterDate(anyLong(), any(LocalDate.class))).thenAnswer(inv -> {
            final Long loanId = inv.getArgument(0);
            final LocalDate date = inv.getArgument(1);
            return inMemoryPrepaymentsByTxId.values().stream()
                    .anyMatch(p -> loanId.equals(p.getLoanId()) && !p.isReversed() && p.getTransactionDate().isAfter(date));
        });

        // Wire in-memory rediscount repositories
        lenient().when(rateHistoryRepository.save(any(LoanRediscountRateHistory.class))).thenAnswer(inv -> {
            final LoanRediscountRateHistory rh = inv.getArgument(0);
            if (rh.getId() == null) {
                ReflectionTestUtils.setField(rh, "id", idSeq.incrementAndGet());
            }
            inMemoryRateHistory.add(rh);
            return rh;
        });
        lenient().when(rateHistoryRepository.findByLoanIdOrderByEffectiveFromDateAscIdAsc(anyLong())).thenAnswer(inv -> {
            final Long loanId = inv.getArgument(0);
            return inMemoryRateHistory.stream().filter(rh -> loanId.equals(rh.getLoanId())).toList();
        });

        lenient().when(obligationRepository.save(any(LoanRediscountObligation.class))).thenAnswer(inv -> {
            final LoanRediscountObligation ob = inv.getArgument(0);
            if (ob.getId() == null) {
                ReflectionTestUtils.setField(ob, "id", idSeq.incrementAndGet());
            }
            for (final LoanRediscountInstallment inst : ob.getInstallments()) {
                if (inst.getId() == null) {
                    ReflectionTestUtils.setField(inst, "id", idSeq.incrementAndGet());
                }
            }
            inMemoryObligationsByLoan.put(ob.getLoan().getId(), ob);
            inMemoryObligationsById.put(ob.getId(), ob);
            return ob;
        });
        lenient().when(obligationRepository.findByLoanId(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(inMemoryObligationsByLoan.get(inv.getArgument(0))));
        lenient().when(obligationRepository.findById(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(inMemoryObligationsById.get(inv.getArgument(0))));

        lenient().when(rediscountTransactionRepository.save(any(LoanRediscountTransaction.class))).thenAnswer(inv -> {
            final LoanRediscountTransaction tx = inv.getArgument(0);
            if (tx.getId() == null) {
                ReflectionTestUtils.setField(tx, "id", idSeq.incrementAndGet());
            }
            inMemoryRediscountTxns.put(tx.getId(), tx);
            return tx;
        });
        lenient().when(rediscountTransactionRepository.saveAndFlush(any(LoanRediscountTransaction.class))).thenAnswer(inv -> {
            final LoanRediscountTransaction tx = inv.getArgument(0);
            if (tx.getId() == null) {
                ReflectionTestUtils.setField(tx, "id", idSeq.incrementAndGet());
            }
            inMemoryRediscountTxns.put(tx.getId(), tx);
            return tx;
        });
        lenient().when(rediscountTransactionRepository.findById(anyLong()))
                .thenAnswer(inv -> Optional.ofNullable(inMemoryRediscountTxns.get(inv.getArgument(0))));
        lenient().when(rediscountTransactionRepository.findByObligationIdOrderByTransactionDateAscIdAsc(anyLong())).thenAnswer(inv -> {
            final Long obId = inv.getArgument(0);
            return inMemoryRediscountTxns.values().stream().filter(t -> obId.equals(t.getObligation().getId())).sorted((a, b) -> {
                int cmp = a.getTransactionDate().compareTo(b.getTransactionDate());
                return cmp != 0 ? cmp : a.getId().compareTo(b.getId());
            }).toList();
        });
        lenient().when(loanScheduleHistoryWritePlatformService.createLoanScheduleArchive(any(), any(), any())).thenReturn(List.of());

        realGenerator = setupRealCumulativeGenerator();

        prepaymentService = new LoanExtraordinaryPrepaymentService(prepaymentRepository, scheduleCalculator, rateHistoryRepository,
                obligationRepository, reprocessLoanTransactionsService, loanBalanceService, loanChargeService);

        final LoanRediscountAccountingService rediscountAccountingService = new LoanRediscountAccountingService(accountingProcessorHelper,
                journalEntryRepository);
        final LoanScheduleComponent loanScheduleComponent = new LoanScheduleComponent(loanBalanceService);

        rediscountService = new LoanRediscountWritePlatformServiceImpl(securityContext, fromJsonHelper, loanRepositoryWrapper,
                obligationRepository, rediscountInstallmentRepository, rediscountTransactionRepository, rateHistoryRepository,
                scheduleCalculator, rediscountAccountingService, paymentDetailWritePlatformService, loanUtilService,
                new LoanTermVariationsMapper(), loanScheduleFactory, transactionProcessorFactory, loanScheduleComponent,
                reprocessLoanTransactionsService, loanScheduleHistoryWritePlatformService, loanRepaymentScheduleHistoryRepository,
                loanChargeService, loanAccrualsProcessingService);
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    // =========================================================================
    // 1. Flat Insurance Charges (Life L 40 + Damage L 60) + REDUCE_TERM + Undo LIFO
    // =========================================================================

    @Test
    void shouldAdjustFlatInsuranceChargesOnReduceTermAndRestoreExactlyOnLifoUndo() {
        final BigDecimal principal = new BigDecimal("12000.00");
        final Loan loan = buildDecliningLoan(301L, principal, new BigDecimal("12.000000"), null, 12, false);

        // Attach 2 FLAT INSTALLMENT_FEE charges: Life L 40 + Damage L 60 = L 100/installment
        final LoanCharge lifeCharge = createFlatInstallmentFee(loan, 10L, new BigDecimal("40.00"));
        final LoanCharge damageCharge = createFlatInstallmentFee(loan, 11L, new BigDecimal("60.00"));
        addChargeToLoan(loan, lifeCharge);
        addChargeToLoan(loan, damageCharge);
        for (final LoanRepaymentScheduleInstallment inst : loan.getRepaymentScheduleInstallments()) {
            ReflectionTestUtils.setField(inst, "feeChargesCharged", new BigDecimal("100.00"));
        }

        assertEquals(0, new BigDecimal("480.00").compareTo(lifeCharge.amount()));
        assertEquals(0, new BigDecimal("720.00").compareTo(damageCharge.amount()));

        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
        final List<ScheduleRow> originalSchedule = snapshotSchedule(loan);
        final LocalDate originalMaturity = loan.getExpectedMaturityDate();

        // Apply REDUCE_TERM prepayment on installment 2 that cuts exactly 3 trailing installments (12 -> 9)
        final LoanRepaymentScheduleInstallment target = loan.getRepaymentScheduleInstallments().get(1);
        final BigDecimal targetDue = installmentDue(target);
        final BigDecimal extra = new BigDecimal("3100.00");

        final LoanExtraordinaryPrepaymentService.SnapshotContext ctx = prepaymentService.validateAndApplyBeforeRepayment(loan,
                LocalDate.of(2026, 3, 1), targetDue.add(extra), LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM);

        final LoanTransaction prepaymentTx = mockTx(501L, LocalDate.of(2026, 3, 1), false);
        addTxToLoan(loan, prepaymentTx);
        final LoanExtraordinaryPrepayment record = prepaymentService.recordAppliedPrepayment(loan, prepaymentTx, ctx);

        // Exactly 3 trailing installments removed (12 -> 9)
        assertEquals(9, loan.getRepaymentScheduleInstallments().size(), "Expected 3 trailing installments removed");
        assertEquals(LocalDate.of(2026, 10, 1), loan.getExpectedMaturityDate());
        assertEquals(0, principal.compareTo(sumPrincipal(loan)));

        // Target installment fees must NOT inflate
        assertEquals(0, new BigDecimal("100.00").compareTo(target.getFeeChargesCharged(USD).getAmount()));

        // Removed 3 installments -> 6 LoanInstallmentCharge entries removed (3 from life + 3 from damage)
        assertEquals(9, lifeCharge.getLoanInstallmentCharge().size());
        assertEquals(9, damageCharge.getLoanInstallmentCharge().size());
        assertEquals(0, new BigDecimal("360.00").compareTo(lifeCharge.amount()));
        assertEquals(0, new BigDecimal("540.00").compareTo(damageCharge.amount()));
        final BigDecimal totalFeesReduced = new BigDecimal("1200.00").subtract(lifeCharge.amount().add(damageCharge.amount()));
        assertEquals(0, new BigDecimal("300.00").compareTo(totalFeesReduced), "Total FLAT fees must drop by 3 * 100 = 300");

        // Undo LIFO
        final boolean undone = prepaymentService.handleUndoIfExtraordinaryPrepayment(loan, prepaymentTx, BigDecimal.ZERO);
        assertTrue(undone);
        assertTrue(record.isReversed());

        // Exact restoration of 12 installments, 24 LoanInstallmentCharges, LoanCharge.amount, and maturity date
        assertEquals(12, loan.getRepaymentScheduleInstallments().size());
        assertEquals(originalMaturity, loan.getExpectedMaturityDate());
        assertScheduleEquals(originalSchedule, snapshotSchedule(loan));
        assertEquals(12, lifeCharge.getLoanInstallmentCharge().size());
        assertEquals(12, damageCharge.getLoanInstallmentCharge().size());
        assertEquals(0, new BigDecimal("480.00").compareTo(lifeCharge.amount()));
        assertEquals(0, new BigDecimal("720.00").compareTo(damageCharge.amount()));
    }

    // =========================================================================
    // 2. Historical Paid Overdue Penalty (OVERDUE_INSTALLMENT) Remains Intact
    // =========================================================================

    @Test
    void shouldPreserveHistoricalPaidOverduePenaltyChargeUntouchedOnReduceTerm() {
        final BigDecimal principal = new BigDecimal("12000.00");
        final Loan loan = buildDecliningLoan(302L, principal, new BigDecimal("12.000000"), null, 12, false);

        // Installments 1 and 2 paid; installment 2 had a historical OVERDUE_INSTALLMENT penalty of 25.50 already paid
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
        final LoanRepaymentScheduleInstallment inst2 = loan.getRepaymentScheduleInstallments().get(1);
        final LoanCharge historicalPenalty = createPaidOverduePenaltyCharge(loan, inst2, new BigDecimal("25.50"));
        addChargeToLoan(loan, historicalPenalty);
        ReflectionTestUtils.setField(inst2, "penaltyCharges", new BigDecimal("25.50"));
        markInstallmentPaid(inst2, LocalDate.of(2026, 3, 5));

        // On installment 3 (2026-04-01), loan is current -> apply REDUCE_TERM extraordinary prepayment
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 4, 1))));
        final LoanRepaymentScheduleInstallment inst3 = loan.getRepaymentScheduleInstallments().get(2);
        final BigDecimal paymentAmount = installmentDue(inst3).add(new BigDecimal("3000.00"));

        prepaymentService.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 4, 1), paymentAmount,
                LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM);

        assertTrue(loan.getRepaymentScheduleInstallments().size() < 12);
        assertEquals(0, principal.compareTo(sumPrincipal(loan)));

        // Historical penalty must remain active, paid, with intact LoanOverdueInstallmentCharge and exact amount 25.50
        assertTrue(historicalPenalty.isActive(), "Historical OVERDUE_INSTALLMENT charge must remain active");
        assertTrue(historicalPenalty.isPaid(), "Historical OVERDUE_INSTALLMENT charge must remain paid");
        assertNotNull(historicalPenalty.getOverdueInstallmentCharge(), "LoanOverdueInstallmentCharge link must be preserved");
        assertEquals(inst2, historicalPenalty.getOverdueInstallmentCharge().getInstallment());
        assertEquals(0, new BigDecimal("25.50").compareTo(historicalPenalty.amount()),
                "Historical penalty amount must not change by even a cent");
    }

    // =========================================================================
    // 3. Rediscount (7% / 12%) + Accounting Split + Rate Change + Mirror Undo
    // =========================================================================

    @Test
    void shouldHandleRediscountSplitRateChangeAndMirrorUndoAfterClientReduceTerm() {
        final BigDecimal principal = new BigDecimal("12000.00");
        final BigDecimal clientRate = new BigDecimal("12.000000");
        final BigDecimal fundingRate = new BigDecimal("7.000000");

        final Loan loan = buildDecliningLoan(303L, principal, clientRate, fundingRate, 12, true);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(303L)).thenReturn(loan);
        lenient().when(loanRepositoryWrapper.findOneWithNotFoundDetection(303L, true)).thenReturn(loan);
        lenient().when(loanRepositoryWrapper.saveAndFlush(loan)).thenReturn(loan);

        // Create Fund mirror obligation (12 mirror installments at 7.0%)
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, DISBURSEMENT_DATE)));
        rediscountService.createObligationOnDisbursement(loan, DISBURSEMENT_DATE, true);
        final LoanRediscountObligation obligation = inMemoryObligationsByLoan.get(303L);
        assertNotNull(obligation);
        assertEquals(12, obligation.getInstallments().size());
        final List<MirrorRow> originalMirror = snapshotMirror(obligation);

        // Pay installment 1 on client loan
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));

        // Apply extraordinary principal prepayment (REDUCE_TERM) on client installment 2
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 3, 1))));
        final LoanRepaymentScheduleInstallment inst2 = loan.getRepaymentScheduleInstallments().get(1);
        final BigDecimal inst2Interest = inst2.getInterestCharged();
        final BigDecimal extra = new BigDecimal("3000.00");
        final BigDecimal totalPayment = installmentDue(inst2).add(extra);

        final LoanExtraordinaryPrepaymentService.SnapshotContext ctx = prepaymentService.validateAndApplyBeforeRepayment(loan,
                LocalDate.of(2026, 3, 1), totalPayment, LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM);
        final LoanTransaction clientPrepayTx = mockTx(601L, LocalDate.of(2026, 3, 1), false);
        addTxToLoan(loan, clientPrepayTx);
        prepaymentService.recordAppliedPrepayment(loan, clientPrepayTx, ctx);

        final int reducedClientCount = loan.getRepaymentScheduleInstallments().size();
        assertTrue(reducedClientCount < 12, "Client schedule must have fewer than 12 rows after REDUCE_TERM");
        assertEquals(0, principal.compareTo(sumPrincipal(loan)));

        // Verify exact accounting split (7.0% / 12.0%) on inst2 interest + 100% of principal+extra to LOAN_PORTFOLIO
        final BigDecimal totalPrincipalPaid = inst2.getPrincipal(); // original inst2 principal + 3000.00 extra
        final LoanTransactionToRepaymentScheduleMapping inst2Mapping = mock(LoanTransactionToRepaymentScheduleMapping.class);
        when(inst2Mapping.getInterestPortion()).thenReturn(inst2Interest);
        when(inst2Mapping.getLoanRepaymentScheduleInstallment()).thenReturn(inst2);
        when(clientPrepayTx.getInterestPortion()).thenReturn(inst2Interest);
        when(clientPrepayTx.getLoanTransactionToRepaymentScheduleMappings()).thenReturn(Set.of(inst2Mapping));
        final InterestSplit split = splitCalculator.computeSplit(loan, clientPrepayTx, inMemoryRateHistory);
        assertEquals(0, inst2Interest.compareTo(split.fundedInterest().add(split.intermediationInterest())),
                "Interest split must conserve every cent");
        assertCashAccountingDoubleEntryWithExactSplit(totalPayment, totalPrincipalPaid, inst2Interest, split.fundedInterest(),
                split.intermediationInterest());

        // Mark inst2 paid so subsequent rate change applies cleanly to remaining unpaid installments (3..N)
        markInstallmentPaid(inst2, LocalDate.of(2026, 3, 1));

        // Apply changeClientRate (12.0% -> 13.0%) effective 2026-04-01 without principal.mismatch
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 3, 15))));
        rediscountService.changeClientRate(303L, jsonCmd("""
                {
                  "effectiveFromDate": "2026-04-01",
                  "newClientAnnualRate": 13.00,
                  "note": "Post-prepayment rate adjustment"
                }
                """));
        assertEquals(0, principal.compareTo(sumPrincipal(loan)), "Principal must remain conserved after rate change");

        // On the Fund mirror: prepayObligation(REDUCE_TERM) then undoTransaction
        // Verify rebuildScheduleFromRemainingTransactions restores all 12 mirror rows cleanly even though client has <
        // 12 rows
        final var prepayMirrorResult = rediscountService.prepayObligation(303L, jsonCmd("""
                {
                  "transactionDate": "2026-03-15",
                  "transactionAmount": 2500.00,
                  "recalculationStrategy": "REDUCE_TERM"
                }
                """));
        final long activeMirrorRowsAfterPrepay = obligation.getInstallments().stream()
                .filter(i -> i.getPrincipalAmount().compareTo(BigDecimal.ZERO) > 0).count();
        assertTrue(activeMirrorRowsAfterPrepay < 12,
                "Mirror active rows should shrink after mirror REDUCE_TERM (was " + activeMirrorRowsAfterPrepay + ")");

        rediscountService.undoTransaction(303L, prepayMirrorResult.getSubResourceId());

        assertEquals(12, obligation.getInstallments().size(),
                "Mirror undo must restore all 12 original mirror rows even when client loan has " + reducedClientCount + " rows");
        assertMirrorEquals(originalMirror, snapshotMirror(obligation));
    }

    // =========================================================================
    // 4. Two Consecutive Prepayments (REDUCE_TERM -> REDUCE_INSTALLMENT) + LIFO Undo
    // =========================================================================

    @Test
    void shouldEnforceLifoAndRestoreExactScheduleAcrossTwoConsecutivePrepayments() {
        final BigDecimal principal = new BigDecimal("12000.00");
        final Loan loan = buildDecliningLoan(304L, principal, new BigDecimal("12.000000"), null, 12, false);

        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(1), LocalDate.of(2026, 3, 1));
        final List<ScheduleRow> originalSchedule = snapshotSchedule(loan);
        final LocalDate originalMaturity = loan.getExpectedMaturityDate();

        // Prepayment 1: REDUCE_TERM on installment 3 (2026-04-01)
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 4, 1))));
        final LoanRepaymentScheduleInstallment inst3 = loan.getRepaymentScheduleInstallments().get(2);
        final LoanExtraordinaryPrepaymentService.SnapshotContext ctx1 = prepaymentService.validateAndApplyBeforeRepayment(loan,
                LocalDate.of(2026, 4, 1), installmentDue(inst3).add(new BigDecimal("2000.00")),
                LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM);
        final LoanTransaction tx1 = mockTx(701L, LocalDate.of(2026, 4, 1), false);
        addTxToLoan(loan, tx1);
        final LoanExtraordinaryPrepayment rec1 = prepaymentService.recordAppliedPrepayment(loan, tx1, ctx1);
        markInstallmentPaid(inst3, LocalDate.of(2026, 4, 1));

        final List<ScheduleRow> afterPrepay1Schedule = snapshotSchedule(loan);
        final LocalDate afterPrepay1Maturity = loan.getExpectedMaturityDate();
        assertTrue(afterPrepay1Schedule.size() < 12);

        // Prepayment 2: REDUCE_INSTALLMENT on installment 4 (2026-05-01)
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 5, 1))));
        final LoanRepaymentScheduleInstallment inst4 = loan.getRepaymentScheduleInstallments().get(3);
        final LoanExtraordinaryPrepaymentService.SnapshotContext ctx2 = prepaymentService.validateAndApplyBeforeRepayment(loan,
                LocalDate.of(2026, 5, 1), installmentDue(inst4).add(new BigDecimal("1500.00")),
                LoanExtraordinaryPrepaymentStrategy.REDUCE_INSTALLMENT);
        final LoanTransaction tx2 = mockTx(702L, LocalDate.of(2026, 5, 1), false);
        addTxToLoan(loan, tx2);
        final LoanExtraordinaryPrepayment rec2 = prepaymentService.recordAppliedPrepayment(loan, tx2, ctx2);

        assertEquals(afterPrepay1Schedule.size(), loan.getRepaymentScheduleInstallments().size());
        assertEquals(0, principal.compareTo(sumPrincipal(loan)));

        // Out-of-order Undo of Prepayment 1 while Prepayment 2 is active -> REJECTED
        final GeneralPlatformDomainRuleException lifoEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> prepaymentService.handleUndoIfExtraordinaryPrepayment(loan, tx1, BigDecimal.ZERO));
        assertEquals("error.msg.loan.extraordinary.prepayment.undo.requires.lifo", lifoEx.getGlobalisationMessageCode());

        // Undo Prepayment 2 (LIFO) -> restores exact schedule after Prepayment 1
        assertTrue(prepaymentService.handleUndoIfExtraordinaryPrepayment(loan, tx2, BigDecimal.ZERO));
        assertTrue(rec2.isReversed());
        when(tx2.isReversed()).thenReturn(true);
        assertScheduleEquals(afterPrepay1Schedule, snapshotSchedule(loan));
        assertEquals(afterPrepay1Maturity, loan.getExpectedMaturityDate());

        // Undo Prepayment 1 (LIFO) -> restores exact original 12-installment schedule
        assertTrue(prepaymentService.handleUndoIfExtraordinaryPrepayment(loan, tx1, BigDecimal.ZERO));
        assertTrue(rec1.isReversed());
        assertEquals(12, loan.getRepaymentScheduleInstallments().size());
        assertEquals(originalMaturity, loan.getExpectedMaturityDate());
        assertScheduleEquals(originalSchedule, snapshotSchedule(loan));
    }

    // =========================================================================
    // 5. Invariability of Native Mode ADVANCE_INSTALLMENTS (and omitted)
    // =========================================================================

    @Test
    void shouldNotInvokeExtraordinaryPrepaymentOrAlterScheduleForNativeAdvanceInstallmentsMode() {
        final Loan loan = buildDecliningLoan(305L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), null, 12, false);
        final List<ScheduleRow> scheduleBefore = snapshotSchedule(loan);

        final LoanAssembler loanAssembler = mock(LoanAssembler.class);
        final LoanTransactionValidator loanTransactionValidator = mock(LoanTransactionValidator.class);
        final LoanAccountDomainService loanAccountDomainService = mock(LoanAccountDomainService.class);
        final PaymentDetailWritePlatformService paymentDetailService = mock(PaymentDetailWritePlatformService.class);
        final ExternalIdFactory externalIdFactory = mock(ExternalIdFactory.class);
        final LoanExtraordinaryPrepaymentService mockPrepaymentService = mock(LoanExtraordinaryPrepaymentService.class);
        final BusinessEventNotifierService eventNotifier = mock(BusinessEventNotifierService.class);

        final LoanWritePlatformServiceJpaRepositoryImpl writeService = new LoanWritePlatformServiceJpaRepositoryImpl(securityContext,
                loanTransactionValidator, null, loanRepositoryWrapper, loanAccountDomainService, null, null, null, loanAssembler, null,
                paymentDetailService, null, null, null, null, null, null, null, null, null, null, null, null, null, eventNotifier, null,
                mock(LoanUtilService.class), null, null, null, null, null, null, null, null, null, null, externalIdFactory, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                mockPrepaymentService);

        when(loanAssembler.assembleFrom(305L)).thenReturn(loan);
        when(externalIdFactory.createFromCommand(any(), anyString())).thenReturn(ExternalId.empty());
        final LoanTransaction returnedTx = mock(LoanTransaction.class);
        when(returnedTx.getLoan()).thenReturn(loan);
        when(returnedTx.getId()).thenReturn(901L);
        when(returnedTx.getExternalId()).thenReturn(ExternalId.empty());
        when(loanAccountDomainService.makeRepayment(any(), any(), any(), any(), any(), any(), any(), anyBoolean(), any(), anyBoolean(),
                any(), anyBoolean())).thenReturn(returnedTx);

        // Case A: explicit ADVANCE_INSTALLMENTS
        final JsonCommand advanceCmd = jsonCmd("""
                {
                  "transactionDate": "2026-02-01",
                  "transactionAmount": 2500.00,
                  "excessPaymentMode": "ADVANCE_INSTALLMENTS",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en"
                }
                """);
        writeService.makeLoanRepayment(LoanTransactionType.REPAYMENT, 305L, advanceCmd, false);

        // Case B: omitted excessPaymentMode
        final JsonCommand defaultCmd = jsonCmd("""
                {
                  "transactionDate": "2026-02-01",
                  "transactionAmount": 2500.00,
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en"
                }
                """);
        writeService.makeLoanRepayment(LoanTransactionType.REPAYMENT, 305L, defaultCmd, false);

        verify(mockPrepaymentService, never()).validateAndApplyBeforeRepayment(any(), any(), any(), any());
        verify(mockPrepaymentService, never()).recordAppliedPrepayment(any(), any(), any());
        assertTrue(inMemoryPrepaymentsByTxId.isEmpty(), "No row may be created in m_loan_extraordinary_prepayment");
        assertScheduleEquals(scheduleBefore, snapshotSchedule(loan));
    }

    // =========================================================================
    // Helper Methods
    // =========================================================================

    private void assertCashAccountingDoubleEntryWithExactSplit(final BigDecimal totalPayment, final BigDecimal principalPaid,
            final BigDecimal interestPaid, final BigDecimal fundedInterest, final BigDecimal intermediationInterest) {
        final AccountingProcessorHelper helper = mock(AccountingProcessorHelper.class);
        final JournalEntryWritePlatformService jeWriteService = mock(JournalEntryWritePlatformService.class);
        final CashBasedAccountingProcessorForLoan processor = new CashBasedAccountingProcessorForLoan(helper, jeWriteService,
                new LoanCommonAccountingHelper(helper));

        record Entry(boolean debit, int accountType, BigDecimal amount) {
        }
        final List<Entry> entries = new ArrayList<>();
        when(helper.getOfficeById(1L)).thenReturn(headOffice);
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
            final CashAccountsForLoan type = inv.getArgument(2);
            entries.add(new Entry(false, type.getValue(), inv.getArgument(8)));
            return null;
        }).when(helper).createCreditJournalEntryForLoan(any(Office.class), anyString(), any(CashAccountsForLoan.class), anyLong(), any(),
                anyLong(), anyString(), any(LocalDate.class), any(BigDecimal.class));
        lenient().doAnswer(inv -> {
            entries.add(new Entry(false, inv.getArgument(2), inv.getArgument(7)));
            return null;
        }).when(helper).createCreditJournalEntryForLoanCharges(any(Office.class), anyString(), anyInt(), anyLong(), anyLong(), anyString(),
                any(LocalDate.class), any(BigDecimal.class), anyList());

        final LoanTransactionEnumData repaymentType = mock(LoanTransactionEnumData.class);
        when(repaymentType.isRepaymentType()).thenReturn(true);

        final LoanTransactionDTO txnDto = new LoanTransactionDTO(1L, 3L, "L601", LocalDate.of(2026, 3, 1), repaymentType, totalPayment,
                principalPaid, interestPaid, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false, Collections.emptyList(),
                Collections.emptyList(), false, null, null, null, null, null);
        txnDto.setRediscountFundedInterest(fundedInterest);
        txnDto.setRediscountIntermediationInterest(intermediationInterest);

        final LoanDTO loanDto = new LoanDTO(303L, 1L, 1L, "USD", true, false, false, List.of(txnDto), false, false, null, false, false,
                null, null, null);
        processor.createJournalEntriesForLoan(loanDto);

        final BigDecimal debits = entries.stream().filter(Entry::debit).map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        final BigDecimal credits = entries.stream().filter(e -> !e.debit()).map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, debits.compareTo(credits), "Double entry unbalanced: debits=" + debits + " credits=" + credits);
        assertTrue(entries.stream().allMatch(e -> e.amount().compareTo(BigDecimal.ZERO) > 0), "Zero-amount journal entry is forbidden");

        assertTrue(entries.stream().anyMatch(e -> !e.debit() && e.accountType() == CashAccountsForLoan.LOAN_PORTFOLIO.getValue()
                && e.amount().compareTo(principalPaid) == 0), "100% of principal + extra must credit LOAN_PORTFOLIO");
        assertTrue(entries.stream().anyMatch(e -> !e.debit() && e.accountType() == CashAccountsForLoan.INTEREST_ON_LOANS.getValue()
                && e.amount().compareTo(fundedInterest) == 0), "Funded interest (7/12) must credit INTEREST_ON_LOANS");
        assertTrue(
                entries.stream()
                        .anyMatch(e -> !e.debit() && e.accountType() == CashAccountsForLoan.REDISCOUNT_INTERMEDIATION_INCOME.getValue()
                                && e.amount().compareTo(intermediationInterest) == 0),
                "Intermediation interest (5/12) must credit REDISCOUNT_INTERMEDIATION_INCOME");
    }

    private CumulativeDecliningBalanceInterestLoanScheduleGenerator setupRealCumulativeGenerator() {
        final CurrencyMapper currencyMapper = mock(CurrencyMapper.class);
        lenient().when(currencyMapper.map(any(MonetaryCurrency.class))).thenReturn(USD_DATA);
        final CumulativeDecliningBalanceInterestLoanScheduleGenerator generator = new CumulativeDecliningBalanceInterestLoanScheduleGenerator(
                new DefaultScheduledDateGenerator(), new DefaultPaymentPeriodsInOneYearCalculator(), mock(LoanTransactionRepository.class),
                currencyMapper);
        lenient().when(loanScheduleFactory.create(LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE)).thenReturn(generator);
        lenient().when(transactionProcessorFactory.determineProcessor(any()))
                .thenReturn(new InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor(mock(ExternalIdFactory.class),
                        mock(LoanChargeValidator.class), loanBalanceService));
        lenient().when(loanUtilService.buildScheduleGeneratorDTO(any(Loan.class), any())).thenAnswer(inv -> {
            final Loan l = inv.getArgument(0);
            final LocalDate recalcFrom = inv.getArgument(1);
            return new ScheduleGeneratorDTO(loanScheduleFactory, USD_DATA, recalcFrom,
                    new HolidayDetailDTO(false, List.<Holiday>of(),
                            new WorkingDays("FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,TU,WE,TH,FR,SA,SU", 1, false, false)),
                    null, null, l.getExpectedFirstRepaymentOnDate(), null, 0L, null, null, null, false, 30, false, false, false, false,
                    false);
        });
        return generator;
    }

    private Loan buildDecliningLoan(final Long loanId, final BigDecimal principal, final BigDecimal clientRate,
            final BigDecimal fundingRate, final int numberOfRepayments, final boolean rediscounted) {
        final LoanProductRelatedDetail detail = new LoanProductRelatedDetail(USD, principal, clientRate, PeriodFrequencyType.YEARS,
                clientRate, InterestMethod.DECLINING_BALANCE, InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, false, 1,
                PeriodFrequencyType.MONTHS, numberOfRepayments, 0, 0, 0, 0, AmortizationMethod.EQUAL_INSTALLMENTS, BigDecimal.ZERO, 0,
                DaysInMonthType.DAYS_30.getValue(), DaysInYearType.DAYS_365.getValue(), false, false, false, null, false,
                LoanScheduleType.CUMULATIVE, LoanScheduleProcessingType.HORIZONTAL, 0, false, List.of(), LoanChargeOffBehaviour.REGULAR,
                false, DaysInYearCustomStrategyType.FULL_LEAP_YEAR, false, null, null, null, null, false, null, null, null, false);

        final LoanProduct product = mock(LoanProduct.class);
        lenient().when(product.getId()).thenReturn(1L);
        lenient().when(product.getName()).thenReturn(rediscounted ? "Rediscounted Product" : "Standard Product");
        lenient().when(product.getLoanProductRelatedDetail()).thenReturn(detail);
        lenient().when(product.getAccountingRule()).thenReturn(AccountingRuleType.CASH_BASED);
        lenient().when(product.isAccountingDisabled()).thenReturn(false);
        lenient().when(product.isRediscounted()).thenReturn(rediscounted);
        lenient().when(product.getRediscountFundingRate()).thenReturn(fundingRate);
        lenient().when(product.isRediscountSimultaneousByDefault()).thenReturn(rediscounted);
        lenient().when(product.isMultiDisburseLoan()).thenReturn(false);
        lenient().when(product.isLinkedToFloatingInterestRate()).thenReturn(false);

        final Client client = mock(Client.class);
        lenient().when(client.getOffice()).thenReturn(headOffice);
        lenient().when(client.getDisplayName()).thenReturn("Client " + loanId);

        final Fund fund = mock(Fund.class);
        lenient().when(fund.getId()).thenReturn(2L);
        lenient().when(fund.getName()).thenReturn("Fondo Aportaciones");

        final Loan loan = Loan.newIndividualLoanApplication("LN-" + loanId, client, AccountType.INDIVIDUAL, product, fund, null, null,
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
        ReflectionTestUtils.setField(loan, "charges", new HashSet<LoanCharge>());
        ReflectionTestUtils.setField(loan, "loanTransactions", new ArrayList<LoanTransaction>());
        if (rediscounted) {
            loan.setRediscounted(true);
            loan.setRediscountFundingRate(fundingRate);
        }

        final ScheduleGeneratorDTO dto = loanUtilService.buildScheduleGeneratorDTO(loan, null);
        final LoanApplicationTerms terms = new LoanTermVariationsMapper().constructLoanApplicationTerms(dto, loan);
        final LoanScheduleModel model = realGenerator.generate(MoneyHelper.getMathContext(), terms, new HashSet<>(),
                dto.getHolidayDetailDTO());
        final List<LoanRepaymentScheduleInstallment> installments = new ArrayList<>();
        for (final LoanScheduleModelPeriod period : model.getPeriods()) {
            if (period.isRepaymentPeriod()) {
                installments.add(new LoanRepaymentScheduleInstallment(loan, period.periodNumber(), period.periodFromDate(),
                        period.periodDueDate(), period.principalDue(), period.interestDue(), period.feeChargesDue(),
                        period.penaltyChargesDue(), false, Set.of()));
            }
        }
        ReflectionTestUtils.setField(loan, "repaymentScheduleInstallments", installments);
        loan.updateLoanScheduleDependentDerivedFields();
        return loan;
    }

    private LoanCharge createFlatInstallmentFee(final Loan loan, final Long chargeDefId, final BigDecimal amountPerInstallment) {
        final Charge chargeDef = mock(Charge.class);
        lenient().when(chargeDef.getId()).thenReturn(chargeDefId);
        lenient().when(chargeDef.getCurrencyCode()).thenReturn("USD");

        final LoanCharge lc = new LoanCharge();
        ReflectionTestUtils.setField(lc, "loan", loan);
        ReflectionTestUtils.setField(lc, "charge", chargeDef);
        ReflectionTestUtils.setField(lc, "chargeTime", ChargeTimeType.INSTALMENT_FEE.getValue());
        ReflectionTestUtils.setField(lc, "chargeCalculation", ChargeCalculationType.FLAT.getValue());
        ReflectionTestUtils.setField(lc, "chargePaymentMode", ChargePaymentMode.REGULAR.getValue());
        ReflectionTestUtils.setField(lc, "amountOrPercentage", amountPerInstallment);
        ReflectionTestUtils.setField(lc, "active", true);
        ReflectionTestUtils.setField(lc, "penaltyCharge", false);

        final Set<LoanInstallmentCharge> lics = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (final LoanRepaymentScheduleInstallment inst : loan.getRepaymentScheduleInstallments()) {
            final LoanInstallmentCharge lic = new LoanInstallmentCharge(amountPerInstallment, lc, inst);
            lics.add(lic);
            inst.getInstallmentCharges().add(lic);
            total = total.add(amountPerInstallment);
        }
        ReflectionTestUtils.setField(lc, "loanInstallmentCharge", lics);
        ReflectionTestUtils.setField(lc, "amount", total);
        ReflectionTestUtils.setField(lc, "amountOutstanding", total);
        return lc;
    }

    private LoanCharge createPaidOverduePenaltyCharge(final Loan loan, final LoanRepaymentScheduleInstallment inst,
            final BigDecimal amount) {
        final Charge chargeDef = mock(Charge.class);
        lenient().when(chargeDef.getId()).thenReturn(20L);
        lenient().when(chargeDef.getCurrencyCode()).thenReturn("USD");

        final LoanCharge lc = new LoanCharge();
        ReflectionTestUtils.setField(lc, "loan", loan);
        ReflectionTestUtils.setField(lc, "charge", chargeDef);
        ReflectionTestUtils.setField(lc, "chargeTime", ChargeTimeType.OVERDUE_INSTALLMENT.getValue());
        ReflectionTestUtils.setField(lc, "chargeCalculation", ChargeCalculationType.PERCENT_OF_AMOUNT.getValue());
        ReflectionTestUtils.setField(lc, "chargePaymentMode", ChargePaymentMode.REGULAR.getValue());
        ReflectionTestUtils.setField(lc, "amountOrPercentage", new BigDecimal("5.00"));
        ReflectionTestUtils.setField(lc, "amount", amount);
        ReflectionTestUtils.setField(lc, "amountPaid", amount);
        ReflectionTestUtils.setField(lc, "amountOutstanding", BigDecimal.ZERO);
        ReflectionTestUtils.setField(lc, "paid", true);
        ReflectionTestUtils.setField(lc, "penaltyCharge", true);
        ReflectionTestUtils.setField(lc, "active", true);
        ReflectionTestUtils.setField(lc, "dueDate", inst.getDueDate());
        final LoanOverdueInstallmentCharge oic = new LoanOverdueInstallmentCharge(lc, inst, 1);
        ReflectionTestUtils.setField(lc, "overdueInstallmentCharge", oic);
        return lc;
    }

    private void markInstallmentPaid(final LoanRepaymentScheduleInstallment inst, final LocalDate paidDate) {
        inst.payPrincipalComponent(paidDate, Money.of(USD, inst.getPrincipal()));
        inst.payInterestComponent(paidDate, Money.of(USD, inst.getInterestCharged()));
        if (inst.getFeeChargesCharged(USD).isGreaterThanZero()) {
            inst.payFeeChargesComponent(paidDate, inst.getFeeChargesCharged(USD));
        }
        if (inst.getPenaltyChargesCharged(USD).isGreaterThanZero()) {
            inst.payPenaltyChargesComponent(paidDate, inst.getPenaltyChargesCharged(USD));
        }
        ReflectionTestUtils.setField(inst, "obligationsMet", true);
        ReflectionTestUtils.setField(inst, "obligationsMetOnDate", paidDate);
    }

    private BigDecimal installmentDue(final LoanRepaymentScheduleInstallment inst) {
        return inst.getPenaltyChargesOutstanding(USD).getAmount().add(inst.getFeeChargesOutstanding(USD).getAmount())
                .add(inst.getInterestOutstanding(USD).getAmount()).add(inst.getPrincipalOutstanding(USD).getAmount());
    }

    private BigDecimal sumPrincipal(final Loan loan) {
        return loan.getRepaymentScheduleInstallments().stream().filter(i -> !i.isDownPayment() && !i.isAdditional() && !i.isReAged())
                .map(LoanRepaymentScheduleInstallment::getPrincipal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<ScheduleRow> snapshotSchedule(final Loan loan) {
        return loan.getRepaymentScheduleInstallments().stream().filter(i -> !i.isDownPayment() && !i.isAdditional() && !i.isReAged()).map(
                i -> new ScheduleRow(i.getInstallmentNumber(), i.getFromDate(), i.getDueDate(), i.getPrincipal(), i.getInterestCharged()))
                .toList();
    }

    private List<MirrorRow> snapshotMirror(final LoanRediscountObligation obligation) {
        return obligation.getInstallments().stream().map(i -> new MirrorRow(i.getInstallmentNumber(), i.getFromDate(), i.getDueDate(),
                i.getPrincipalAmount(), i.getInterestCharged())).toList();
    }

    private void assertScheduleEquals(final List<ScheduleRow> expected, final List<ScheduleRow> actual) {
        assertEquals(expected.size(), actual.size(), "Schedule size mismatch");
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).number(), actual.get(i).number());
            assertEquals(expected.get(i).fromDate(), actual.get(i).fromDate());
            assertEquals(expected.get(i).dueDate(), actual.get(i).dueDate());
            assertEquals(0, expected.get(i).principal().compareTo(actual.get(i).principal()),
                    "Principal mismatch at installment " + expected.get(i).number());
            assertEquals(0, expected.get(i).interest().compareTo(actual.get(i).interest()),
                    "Interest mismatch at installment " + expected.get(i).number());
        }
    }

    private void assertMirrorEquals(final List<MirrorRow> expected, final List<MirrorRow> actual) {
        assertEquals(expected.size(), actual.size(), "Mirror schedule size mismatch");
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).number(), actual.get(i).number());
            assertEquals(expected.get(i).fromDate(), actual.get(i).fromDate());
            assertEquals(expected.get(i).dueDate(), actual.get(i).dueDate());
            assertEquals(0, expected.get(i).principal().compareTo(actual.get(i).principal()),
                    "Mirror principal mismatch at installment " + expected.get(i).number());
            assertEquals(0, expected.get(i).interest().compareTo(actual.get(i).interest()),
                    "Mirror interest mismatch at installment " + expected.get(i).number());
        }
    }

    private void addChargeToLoan(final Loan loan, final LoanCharge charge) {
        @SuppressWarnings("unchecked")
        final Set<LoanCharge> charges = (Set<LoanCharge>) ReflectionTestUtils.getField(loan, "charges");
        charges.add(charge);
    }

    private void addTxToLoan(final Loan loan, final LoanTransaction tx) {
        @SuppressWarnings("unchecked")
        final List<LoanTransaction> txns = (List<LoanTransaction>) ReflectionTestUtils.getField(loan, "loanTransactions");
        txns.add(tx);
    }

    private LoanTransaction mockTx(final Long id, final LocalDate date, final boolean reversed) {
        final LoanTransaction tx = mock(LoanTransaction.class);
        lenient().when(tx.getId()).thenReturn(id);
        lenient().when(tx.getTransactionDate()).thenReturn(date);
        lenient().when(tx.isReversed()).thenReturn(reversed);
        lenient().when(tx.isAccrual()).thenReturn(false);
        lenient().when(tx.isAccrualAdjustment()).thenReturn(false);
        return tx;
    }

    private JsonCommand jsonCmd(final String json) {
        final JsonElement parsed = fromJsonHelper.parse(json);
        return JsonCommand.from(json, parsed, fromJsonHelper, "LOAN", null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }
}
