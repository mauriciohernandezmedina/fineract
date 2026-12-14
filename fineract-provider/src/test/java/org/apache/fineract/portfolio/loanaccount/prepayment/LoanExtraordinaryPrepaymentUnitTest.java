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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.accounting.common.AccountingRuleType;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.holiday.domain.Holiday;
import org.apache.fineract.organisation.monetary.data.CurrencyData;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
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
import org.apache.fineract.portfolio.loanaccount.data.ScheduleGeneratorDTO;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanChargeOffBehaviour;
import org.apache.fineract.portfolio.loanaccount.domain.LoanInstallmentCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanOverdueInstallmentCharge;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanStatus;
import org.apache.fineract.portfolio.loanaccount.domain.LoanSummary;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransaction;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionRepository;
import org.apache.fineract.portfolio.loanaccount.domain.transactionprocessor.impl.InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.CumulativeDecliningBalanceInterestLoanScheduleGenerator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.DefaultPaymentPeriodsInOneYearCalculator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.DefaultScheduledDateGenerator;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanApplicationTerms;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleModel;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleModelPeriod;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleProcessingType;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleType;
import org.apache.fineract.portfolio.loanaccount.mapper.LoanTermVariationsMapper;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepayment;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepaymentRepository;
import org.apache.fineract.portfolio.loanaccount.prepayment.domain.LoanExtraordinaryPrepaymentStrategy;
import org.apache.fineract.portfolio.loanaccount.prepayment.service.LoanExtraordinaryPrepaymentService;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistoryRepository;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountScheduleCalculator;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanChargeValidator;
import org.apache.fineract.portfolio.loanaccount.service.LoanBalanceService;
import org.apache.fineract.portfolio.loanaccount.service.LoanChargeService;
import org.apache.fineract.portfolio.loanaccount.service.ReprocessLoanTransactionsService;
import org.apache.fineract.portfolio.loanproduct.domain.AmortizationMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestMethod;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProduct;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.apache.fineract.portfolio.loanproduct.domain.RepaymentStartDateType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class LoanExtraordinaryPrepaymentUnitTest {

    private static final MonetaryCurrency USD = new MonetaryCurrency("USD", 2, null);
    private static final CurrencyData USD_DATA = new CurrencyData("USD", "US Dollar", 2, 1, "$", "USD");
    private static final LocalDate DISBURSEMENT_DATE = LocalDate.of(2026, 1, 1);

    @Mock
    private LoanExtraordinaryPrepaymentRepository prepaymentRepository;
    @Mock
    private LoanRediscountRateHistoryRepository rediscountRateHistoryRepository;
    @Mock
    private LoanRediscountObligationRepository rediscountObligationRepository;
    @Mock
    private ReprocessLoanTransactionsService reprocessLoanTransactionsService;
    @Mock
    private LoanBalanceService loanBalanceService;
    @Mock
    private LoanChargeService loanChargeService;

    private LoanRediscountScheduleCalculator scheduleCalculator;
    private LoanExtraordinaryPrepaymentService service;
    private CumulativeDecliningBalanceInterestLoanScheduleGenerator scheduleGenerator;
    private Office headOffice;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 3, 1))));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        scheduleCalculator = new LoanRediscountScheduleCalculator();
        service = new LoanExtraordinaryPrepaymentService(prepaymentRepository, scheduleCalculator, rediscountRateHistoryRepository,
                rediscountObligationRepository, reprocessLoanTransactionsService, loanBalanceService, loanChargeService);

        CurrencyMapper currencyMapper = mock(CurrencyMapper.class);
        lenient().when(currencyMapper.map(any(MonetaryCurrency.class))).thenReturn(USD_DATA);
        scheduleGenerator = new CumulativeDecliningBalanceInterestLoanScheduleGenerator(new DefaultScheduledDateGenerator(),
                new DefaultPaymentPeriodsInOneYearCalculator(), mock(LoanTransactionRepository.class), currencyMapper);

        headOffice = Office.headOffice("Main Office", DISBURSEMENT_DATE, null);
        lenient().when(prepaymentRepository.existsActiveAfterDate(any(), any())).thenReturn(false);
        lenient().when(rediscountRateHistoryRepository.findByLoanIdOrderByEffectiveFromDateAscIdAsc(any())).thenReturn(List.of());
        lenient().when(rediscountObligationRepository.findByLoanId(any())).thenReturn(Optional.empty());
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    // =========================================================================
    // 1. Exact Principal Conservation with Odd / Prime Amounts & Rates
    // =========================================================================

    @Test
    void shouldConserveExactPrincipalToTheCentWithOddAmountsAndRatesForReduceTermAndReduceInstallment() {
        final BigDecimal[] rates = { new BigDecimal("9.500000"), new BigDecimal("12.750000") };
        final BigDecimal[] extras = { new BigDecimal("1333.33"), new BigDecimal("0.01") };
        final BigDecimal principal = new BigDecimal("10000.01");

        for (final BigDecimal rate : rates) {
            for (final BigDecimal extra : extras) {
                for (final LoanExtraordinaryPrepaymentStrategy strategy : LoanExtraordinaryPrepaymentStrategy.values()) {
                    final Loan loan = buildStandardDecliningLoan(101L, principal, rate, 12, DISBURSEMENT_DATE, LocalDate.of(2026, 2, 1),
                            false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
                    markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));

                    final LoanRepaymentScheduleInstallment inst1Before = loan.getRepaymentScheduleInstallments().get(0);
                    final BigDecimal inst1PrincipalBefore = inst1Before.getPrincipal();
                    final BigDecimal inst1InterestBefore = inst1Before.getInterestCharged();

                    final LoanRepaymentScheduleInstallment target = loan.getRepaymentScheduleInstallments().get(1);
                    final BigDecimal targetDue = installmentDue(target);
                    final BigDecimal paymentAmount = targetDue.add(extra);

                    final LoanExtraordinaryPrepaymentService.SnapshotContext ctx = service.validateAndApplyBeforeRepayment(loan,
                            LocalDate.of(2026, 3, 1), paymentAmount, strategy);

                    assertNotNull(ctx);
                    assertEquals(0, extra.compareTo(ctx.extraPrincipalAmount()),
                            "Extra principal mismatch for rate=" + rate + ", extra=" + extra + ", strategy=" + strategy);
                    assertEquals(0, principal.compareTo(sumPrincipal(loan)),
                            "Principal conservation violated for rate=" + rate + ", extra=" + extra + ", strategy=" + strategy);

                    // Prior installment must remain untouched
                    assertEquals(0, inst1PrincipalBefore.compareTo(inst1Before.getPrincipal()));
                    assertEquals(0, inst1InterestBefore.compareTo(inst1Before.getInterestCharged()));
                }
            }
        }
    }

    // =========================================================================
    // 2. Financial Accuracy: REDUCE_TERM
    // =========================================================================

    @Test
    void shouldMaintainConstantPmtShortenTermAndReduceInterestOnReduceTerm() {
        final BigDecimal principal = new BigDecimal("12000.00");
        final Loan loan = buildStandardDecliningLoan(102L, principal, new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));

        final int originalCount = loan.getRepaymentScheduleInstallments().size();
        final LocalDate originalMaturity = loan.getExpectedMaturityDate();
        final BigDecimal originalTotalInterest = sumInterest(loan);
        final LoanRepaymentScheduleInstallment target = loan.getRepaymentScheduleInstallments().get(1);
        final BigDecimal originalTargetPrincipal = target.getPrincipal();
        final BigDecimal originalTargetInterest = target.getInterestCharged();
        final LoanRepaymentScheduleInstallment firstFutureBefore = loan.getRepaymentScheduleInstallments().get(2);
        final BigDecimal originalPmt = firstFutureBefore.getPrincipal().add(firstFutureBefore.getInterestCharged());

        final BigDecimal extra = new BigDecimal("3000.00");
        final BigDecimal paymentAmount = installmentDue(target).add(extra);

        service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), paymentAmount,
                LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM);

        final List<LoanRepaymentScheduleInstallment> updated = loan.getRepaymentScheduleInstallments();
        assertTrue(updated.size() < originalCount, "REDUCE_TERM must remove trailing installments");
        assertTrue(loan.getExpectedMaturityDate().isBefore(originalMaturity), "expectedMaturityDate must be shortened");
        assertTrue(sumInterest(loan).compareTo(originalTotalInterest) < 0, "Total interest must strictly decrease");
        assertEquals(0, principal.compareTo(sumPrincipal(loan)), "Total principal must remain conserved");

        // Target installment gets extra principal and keeps its original interest
        assertEquals(0, originalTargetPrincipal.add(extra).compareTo(target.getPrincipal()));
        assertEquals(0, originalTargetInterest.compareTo(target.getInterestCharged()));

        // Intermediate future installments keep constant PMT (within 0.01 rounding tolerance)
        for (int i = 2; i < updated.size() - 1; i++) {
            final BigDecimal instPmt = updated.get(i).getPrincipal().add(updated.get(i).getInterestCharged());
            assertTrue(instPmt.subtract(originalPmt).abs().compareTo(new BigDecimal("0.01")) <= 0,
                    "Intermediate installment " + (i + 1) + " PMT " + instPmt + " diverged from " + originalPmt);
        }

        // Final installment total <= original PMT
        final LoanRepaymentScheduleInstallment lastInst = updated.get(updated.size() - 1);
        final BigDecimal lastPmt = lastInst.getPrincipal().add(lastInst.getInterestCharged());
        assertTrue(lastPmt.compareTo(originalPmt.add(new BigDecimal("0.01"))) <= 0,
                "Final installment " + lastPmt + " should be <= original PMT " + originalPmt);
    }

    // =========================================================================
    // 3. Financial Accuracy: REDUCE_INSTALLMENT
    // =========================================================================

    @Test
    void shouldKeepTermAndMaturityAndLowerConstantPmtOnReduceInstallment() {
        final BigDecimal principal = new BigDecimal("12000.00");
        final Loan loan = buildStandardDecliningLoan(103L, principal, new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));

        final int originalCount = loan.getRepaymentScheduleInstallments().size();
        final LocalDate originalMaturity = loan.getExpectedMaturityDate();
        final BigDecimal originalTotalInterest = sumInterest(loan);
        final LoanRepaymentScheduleInstallment firstFutureBefore = loan.getRepaymentScheduleInstallments().get(2);
        final BigDecimal originalPmt = firstFutureBefore.getPrincipal().add(firstFutureBefore.getInterestCharged());

        final LoanRepaymentScheduleInstallment target = loan.getRepaymentScheduleInstallments().get(1);
        final BigDecimal extra = new BigDecimal("3000.00");
        final BigDecimal paymentAmount = installmentDue(target).add(extra);

        service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), paymentAmount,
                LoanExtraordinaryPrepaymentStrategy.REDUCE_INSTALLMENT);

        final List<LoanRepaymentScheduleInstallment> updated = loan.getRepaymentScheduleInstallments();
        assertEquals(originalCount, updated.size(), "REDUCE_INSTALLMENT must preserve installment count");
        assertEquals(originalMaturity, loan.getExpectedMaturityDate(), "REDUCE_INSTALLMENT must preserve maturity date");
        assertTrue(sumInterest(loan).compareTo(originalTotalInterest) < 0, "Total interest must strictly decrease");
        assertEquals(0, principal.compareTo(sumPrincipal(loan)), "Total principal must remain conserved");

        final BigDecimal newPmt = updated.get(2).getPrincipal().add(updated.get(2).getInterestCharged());
        assertTrue(newPmt.compareTo(originalPmt) < 0, "New PMT " + newPmt + " must be strictly lower than original PMT " + originalPmt);

        for (int i = 2; i < updated.size() - 1; i++) {
            final BigDecimal instPmt = updated.get(i).getPrincipal().add(updated.get(i).getInterestCharged());
            assertTrue(instPmt.subtract(newPmt).abs().compareTo(new BigDecimal("0.01")) <= 0,
                    "Intermediate installment " + (i + 1) + " PMT " + instPmt + " diverged from new PMT " + newPmt);
        }
    }

    // =========================================================================
    // 4. Compatibility with 30/360 Fixed Partial Period (Spec 18)
    // =========================================================================

    @Test
    void shouldSupportFixed30DayPartialPeriodScheduleForBothStrategies() {
        final BigDecimal principal = new BigDecimal("10000.00");
        for (final LoanExtraordinaryPrepaymentStrategy strategy : LoanExtraordinaryPrepaymentStrategy.values()) {
            // Disbursed 2026-01-15, first repayment 2026-01-31 -> 13 installments (1 short interest-only + 12
            // amortizing)
            final Loan loan = buildStandardDecliningLoan(104L, principal, new BigDecimal("12.000000"), 12, LocalDate.of(2026, 1, 15),
                    LocalDate.of(2026, 1, 31), false, true, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
            assertEquals(13, loan.getRepaymentScheduleInstallments().size());
            assertTrue(loan.getRepaymentScheduleInstallments().get(0).getPrincipal(USD).isZero());

            // Mark short partial installment 1 paid
            markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 1, 31));
            final BigDecimal inst1InterestBefore = loan.getRepaymentScheduleInstallments().get(0).getInterestCharged();

            // Extraordinary prepayment on installment 2 (due 2026-02-28)
            ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 2, 28))));
            final LoanRepaymentScheduleInstallment inst2 = loan.getRepaymentScheduleInstallments().get(1);
            final BigDecimal extra = new BigDecimal("2500.00");
            final BigDecimal paymentAmount = installmentDue(inst2).add(extra);

            service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 2, 28), paymentAmount, strategy);

            assertEquals(0, principal.compareTo(sumPrincipal(loan)), "Principal conservation failed for 30/360 " + strategy);
            assertEquals(0, inst1InterestBefore.compareTo(loan.getRepaymentScheduleInstallments().get(0).getInterestCharged()),
                    "Short installment 1 must remain untouched");
            if (strategy == LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM) {
                assertTrue(loan.getRepaymentScheduleInstallments().size() < 13);
            } else {
                assertEquals(13, loan.getRepaymentScheduleInstallments().size());
            }
        }
    }

    // =========================================================================
    // 5. Complete Matrix of 10 Deterministic Rejections
    // =========================================================================

    @Test
    void negative01_shouldRejectWhenInterestRecalculationEnabled() {
        final Loan loan = buildStandardDecliningLoan(201L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), true, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        final BigDecimal paymentAmount = installmentDue(loan.getRepaymentScheduleInstallments().get(0)).add(new BigDecimal("1000.00"));

        final GeneralPlatformDomainRuleException ex = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 2, 1), paymentAmount,
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.not.allowed.with.interest.recalculation", ex.getGlobalisationMessageCode());
    }

    @Test
    void negative02_shouldRejectProgressiveScheduleAndFlatInterest() {
        final Loan progressiveLoan = buildStandardDecliningLoan(202L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12,
                DISBURSEMENT_DATE, LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.PROGRESSIVE, InterestMethod.DECLINING_BALANCE);
        final GeneralPlatformDomainRuleException progEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(progressiveLoan, LocalDate.of(2026, 2, 1), new BigDecimal("2000.00"),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.not.allowed.for.progressive.schedule", progEx.getGlobalisationMessageCode());

        final Loan flatLoan = buildStandardDecliningLoan(203L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12,
                DISBURSEMENT_DATE, LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.FLAT);
        final GeneralPlatformDomainRuleException flatEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(flatLoan, LocalDate.of(2026, 2, 1), new BigDecimal("2000.00"),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.not.allowed.for.flat.interest", flatEx.getGlobalisationMessageCode());
    }

    @Test
    void negative03_shouldRejectOverdueUnpaidInstallmentAndUnpaidOverduePenalty() {
        // Case A: Overdue unpaid installment (inst 1 due 2026-02-01, tx date 2026-03-01)
        final Loan overdueLoan = buildStandardDecliningLoan(204L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12,
                DISBURSEMENT_DATE, LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        final GeneralPlatformDomainRuleException overdueEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(overdueLoan, LocalDate.of(2026, 3, 1), new BigDecimal("2500.00"),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.loan.has.overdue.installments", overdueEx.getGlobalisationMessageCode());

        // Case B: All past installments paid, but an OVERDUE_INSTALLMENT penalty still has outstanding balance
        final Loan penaltyLoan = buildStandardDecliningLoan(205L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12,
                DISBURSEMENT_DATE, LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(penaltyLoan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 5));
        final LoanCharge unpaidPenalty = createOverduePenaltyCharge(penaltyLoan, penaltyLoan.getRepaymentScheduleInstallments().get(0),
                new BigDecimal("35.00"), false);
        addChargeToLoan(penaltyLoan, unpaidPenalty);

        final GeneralPlatformDomainRuleException penaltyEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(penaltyLoan, LocalDate.of(2026, 3, 1), new BigDecimal("2500.00"),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.loan.has.overdue.penalties", penaltyEx.getGlobalisationMessageCode());
    }

    @Test
    void negative04_shouldRejectWhenTransactionAmountLessOrEqualTargetDue() {
        final Loan loan = buildStandardDecliningLoan(206L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
        final BigDecimal targetDue = installmentDue(loan.getRepaymentScheduleInstallments().get(1));

        // Equal to targetDue
        final GeneralPlatformDomainRuleException eqEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), targetDue,
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.amount.must.exceed.installment.due", eqEx.getGlobalisationMessageCode());

        // Less than targetDue
        final GeneralPlatformDomainRuleException ltEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), targetDue.subtract(new BigDecimal("10.00")),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_INSTALLMENT));
        assertEquals("error.msg.loan.extraordinary.prepayment.amount.must.exceed.installment.due", ltEx.getGlobalisationMessageCode());
    }

    @Test
    void negative05_shouldRejectFullPayoffWhenExtraPrincipalCoversAllFuturePrincipal() {
        final Loan loan = buildStandardDecliningLoan(207L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
        final BigDecimal targetDue = installmentDue(loan.getRepaymentScheduleInstallments().get(1));
        final BigDecimal futurePrincipal = loan.getRepaymentScheduleInstallments().subList(2, 12).stream()
                .map(LoanRepaymentScheduleInstallment::getPrincipal).reduce(BigDecimal.ZERO, BigDecimal::add);

        // Exact payoff
        final GeneralPlatformDomainRuleException exactEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), targetDue.add(futurePrincipal),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.full.payoff.use.prepay.loan", exactEx.getGlobalisationMessageCode());

        // Over payoff
        final GeneralPlatformDomainRuleException overEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1),
                        targetDue.add(futurePrincipal).add(new BigDecimal("50.00")),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_INSTALLMENT));
        assertEquals("error.msg.loan.extraordinary.prepayment.full.payoff.use.prepay.loan", overEx.getGlobalisationMessageCode());
    }

    @Test
    void negative06_shouldRejectPercentageOfPrincipalInstallmentFees() {
        for (final ChargeCalculationType calcType : List.of(ChargeCalculationType.PERCENT_OF_AMOUNT,
                ChargeCalculationType.PERCENT_OF_AMOUNT_AND_INTEREST)) {
            final Loan loan = buildStandardDecliningLoan(208L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12,
                    DISBURSEMENT_DATE, LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE,
                    InterestMethod.DECLINING_BALANCE);
            markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
            final LoanCharge pctFee = createInstallmentFeeCharge(loan, calcType, new BigDecimal("1.00"));
            addChargeToLoan(loan, pctFee);

            final BigDecimal paymentAmount = installmentDue(loan.getRepaymentScheduleInstallments().get(1)).add(new BigDecimal("1000.00"));
            final GeneralPlatformDomainRuleException ex = assertThrows(GeneralPlatformDomainRuleException.class,
                    () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), paymentAmount,
                            LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
            assertEquals("error.msg.loan.extraordinary.prepayment.percentage.installment.fee.not.supported",
                    ex.getGlobalisationMessageCode());
        }
    }

    @Test
    void negative07_shouldRejectWhenInstallmentChargeHasPriorWaiver() {
        final Loan loan = buildStandardDecliningLoan(209L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));

        final LoanCharge flatFee = createInstallmentFeeCharge(loan, ChargeCalculationType.FLAT, new BigDecimal("40.00"));
        // Waive installment 3 charge
        final LoanInstallmentCharge lic = flatFee.getLoanInstallmentCharge().iterator().next();
        ReflectionTestUtils.setField(lic, "amountWaived", new BigDecimal("40.00"));
        ReflectionTestUtils.setField(lic, "waived", true);
        addChargeToLoan(loan, flatFee);

        final BigDecimal paymentAmount = installmentDue(loan.getRepaymentScheduleInstallments().get(1)).add(new BigDecimal("1000.00"));
        final GeneralPlatformDomainRuleException ex = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), paymentAmount,
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.waived.installment.charge.not.supported", ex.getGlobalisationMessageCode());
    }

    @Test
    void negative08_shouldRejectActiveChargeDueAfterNewMaturityDate() {
        // Case A: SPECIFIED_DUE_DATE charge due on original last installment (2027-01-01)
        final Loan loanA = buildStandardDecliningLoan(210L, new BigDecimal("12000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(loanA.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
        final LoanCharge futureSpecifiedCharge = createSpecifiedDueDateCharge(loanA, LocalDate.of(2027, 1, 1), new BigDecimal("50.00"));
        addChargeToLoan(loanA, futureSpecifiedCharge);

        final BigDecimal payA = installmentDue(loanA.getRepaymentScheduleInstallments().get(1)).add(new BigDecimal("3500.00"));
        final GeneralPlatformDomainRuleException exA = assertThrows(GeneralPlatformDomainRuleException.class, () -> service
                .validateAndApplyBeforeRepayment(loanA, LocalDate.of(2026, 3, 1), payA, LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.charge.due.after.new.maturity", exA.getGlobalisationMessageCode());

        // Case B: Active OVERDUE_INSTALLMENT charge (paid=true so it passes unpaid-penalty check, but dueDate >
        // newMaturity)
        final Loan loanB = buildStandardDecliningLoan(211L, new BigDecimal("12000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        markInstallmentPaid(loanB.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));
        final LoanCharge futureOverdueCharge = createOverduePenaltyCharge(loanB, loanB.getRepaymentScheduleInstallments().get(1),
                new BigDecimal("20.00"), true);
        ReflectionTestUtils.setField(futureOverdueCharge, "dueDate", LocalDate.of(2027, 1, 1));
        addChargeToLoan(loanB, futureOverdueCharge);

        final BigDecimal payB = installmentDue(loanB.getRepaymentScheduleInstallments().get(1)).add(new BigDecimal("3500.00"));
        final GeneralPlatformDomainRuleException exB = assertThrows(GeneralPlatformDomainRuleException.class, () -> service
                .validateAndApplyBeforeRepayment(loanB, LocalDate.of(2026, 3, 1), payB, LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.charge.due.after.new.maturity", exB.getGlobalisationMessageCode());
    }

    @Test
    void negative09_shouldRejectBackdatedActivityBeforeActiveExtraordinaryPrepayment() {
        final Loan loan = buildStandardDecliningLoan(212L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);
        when(prepaymentRepository.existsActiveAfterDate(212L, LocalDate.of(2026, 2, 15))).thenReturn(true);

        final GeneralPlatformDomainRuleException ex = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateNotBlockedByActiveExtraordinaryPrepayment(loan, LocalDate.of(2026, 2, 15)));
        assertEquals("error.msg.loan.extraordinary.prepayment.backdated.activity.blocked", ex.getGlobalisationMessageCode());

        // Also reject backdated extraordinary prepayment before last active loan transaction
        final LoanTransaction laterTx = mock(LoanTransaction.class);
        when(laterTx.isReversed()).thenReturn(false);
        when(laterTx.isAccrual()).thenReturn(false);
        when(laterTx.isAccrualAdjustment()).thenReturn(false);
        when(laterTx.getTransactionDate()).thenReturn(LocalDate.of(2026, 3, 10));
        ReflectionTestUtils.setField(loan, "loanTransactions", new ArrayList<>(List.of(laterTx)));
        markInstallmentPaid(loan.getRepaymentScheduleInstallments().get(0), LocalDate.of(2026, 2, 1));

        final GeneralPlatformDomainRuleException backdatedEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.validateAndApplyBeforeRepayment(loan, LocalDate.of(2026, 3, 1), new BigDecimal("2000.00"),
                        LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM));
        assertEquals("error.msg.loan.extraordinary.prepayment.backdated.not.allowed", backdatedEx.getGlobalisationMessageCode());
    }

    @Test
    void negative10_shouldRejectEditNonLifoUndoAndPriorTransactionUndo() {
        final Loan loan = buildStandardDecliningLoan(213L, new BigDecimal("10000.00"), new BigDecimal("12.000000"), 12, DISBURSEMENT_DATE,
                LocalDate.of(2026, 2, 1), false, false, LoanScheduleType.CUMULATIVE, InterestMethod.DECLINING_BALANCE);

        final LoanTransaction priorTx = mockTx(10L, LocalDate.of(2026, 2, 1), false);
        final LoanTransaction prepaymentTx = mockTx(20L, LocalDate.of(2026, 3, 1), false);
        final LoanTransaction laterTx = mockTx(30L, LocalDate.of(2026, 4, 1), false);
        ReflectionTestUtils.setField(loan, "loanTransactions", new ArrayList<>(List.of(priorTx, prepaymentTx, laterTx)));

        final LoanExtraordinaryPrepayment prepaymentRecord = LoanExtraordinaryPrepayment.create(213L, 20L, LocalDate.of(2026, 3, 1),
                LoanExtraordinaryPrepaymentStrategy.REDUCE_TERM, 2, new BigDecimal("2000.00"), LocalDate.of(2027, 1, 1),
                "{\"installments\":[]}");

        // 10a: Direct Edit (newAmount > 0) rejected
        when(prepaymentRepository.findByLoanTransactionId(20L)).thenReturn(Optional.of(prepaymentRecord));
        final GeneralPlatformDomainRuleException editEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.handleUndoIfExtraordinaryPrepayment(loan, prepaymentTx, new BigDecimal("1500.00")));
        assertEquals("error.msg.loan.extraordinary.prepayment.edit.not.allowed", editEx.getGlobalisationMessageCode());

        // 10b: Undo out of LIFO order (laterTx exists on 2026-04-01) rejected
        final GeneralPlatformDomainRuleException lifoEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.handleUndoIfExtraordinaryPrepayment(loan, prepaymentTx, BigDecimal.ZERO));
        assertEquals("error.msg.loan.extraordinary.prepayment.undo.requires.lifo", lifoEx.getGlobalisationMessageCode());

        // 10c: Undo of prior ordinary transaction while active extraordinary prepayment exists rejected
        when(prepaymentRepository.findByLoanTransactionId(10L)).thenReturn(Optional.empty());
        when(prepaymentRepository.findByLoanIdAndReversedFalseOrderByTransactionDateDescIdDesc(213L)).thenReturn(List.of(prepaymentRecord));
        final GeneralPlatformDomainRuleException priorEx = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> service.handleUndoIfExtraordinaryPrepayment(loan, priorTx, BigDecimal.ZERO));
        assertEquals("error.msg.loan.extraordinary.prepayment.cannot.adjust.prior.transaction", priorEx.getGlobalisationMessageCode());
    }

    // =========================================================================
    // Helper Builders
    // =========================================================================

    private Loan buildStandardDecliningLoan(final Long loanId, final BigDecimal principal, final BigDecimal annualRate,
            final int numberOfRepayments, final LocalDate disbursementDate, final LocalDate firstRepaymentDate,
            final boolean interestRecalculationEnabled, final boolean useFixed30DayPartialPeriod, final LoanScheduleType scheduleType,
            final InterestMethod interestMethod) {
        final LoanProductRelatedDetail detail = new LoanProductRelatedDetail(USD, principal, annualRate, PeriodFrequencyType.YEARS,
                annualRate, interestMethod, InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, useFixed30DayPartialPeriod, 1,
                PeriodFrequencyType.MONTHS, numberOfRepayments, 0, 0, 0, 0, AmortizationMethod.EQUAL_INSTALLMENTS, BigDecimal.ZERO, 0,
                DaysInMonthType.DAYS_30.getValue(), DaysInYearType.DAYS_360.getValue(), false, false, false, null, false, scheduleType,
                LoanScheduleProcessingType.HORIZONTAL, 0, false, List.of(), LoanChargeOffBehaviour.REGULAR, false,
                DaysInYearCustomStrategyType.FULL_LEAP_YEAR, false, null, null, null, null, false, null, null, null, false);
        ReflectionTestUtils.setField(detail, "useFixed30DayPartialPeriod", useFixed30DayPartialPeriod);

        final LoanProduct product = mock(LoanProduct.class);
        lenient().when(product.getId()).thenReturn(1L);
        lenient().when(product.getName()).thenReturn("Standard Product");
        lenient().when(product.getLoanProductRelatedDetail()).thenReturn(detail);
        lenient().when(product.getAccountingRule()).thenReturn(AccountingRuleType.CASH_BASED);
        lenient().when(product.isMultiDisburseLoan()).thenReturn(false);
        lenient().when(product.isLinkedToFloatingInterestRate()).thenReturn(false);

        final Client client = mock(Client.class);
        lenient().when(client.getOffice()).thenReturn(headOffice);

        final Fund fund = mock(Fund.class);
        lenient().when(fund.getId()).thenReturn(2L);

        final Loan loan = Loan.newIndividualLoanApplication("LN-" + loanId, client, AccountType.INDIVIDUAL, product, fund, null, null,
                new InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor(mock(ExternalIdFactory.class),
                        mock(LoanChargeValidator.class), loanBalanceService),
                detail, Set.of(), Set.of(), null, List.of(), null, false, false, null, List.of(), null, ExternalId.empty(),
                mock(LoanApplicationTerms.class), false, disbursementDate, false);
        ReflectionTestUtils.setField(loan, "id", loanId);
        ReflectionTestUtils.setField(loan, "loanStatus", LoanStatus.ACTIVE);
        ReflectionTestUtils.setField(loan, "termFrequency", numberOfRepayments);
        ReflectionTestUtils.setField(loan, "termPeriodFrequencyType", PeriodFrequencyType.MONTHS);
        ReflectionTestUtils.setField(loan, "repaymentStartDateType", RepaymentStartDateType.DISBURSEMENT_DATE);
        ReflectionTestUtils.setField(loan, "expectedDisbursementDate", disbursementDate);
        ReflectionTestUtils.setField(loan, "actualDisbursementDate", disbursementDate);
        ReflectionTestUtils.setField(loan, "expectedFirstRepaymentOnDate", firstRepaymentDate);
        ReflectionTestUtils.setField(loan, "approvedPrincipal", principal);
        ReflectionTestUtils.setField(loan, "netDisbursalAmount", principal);
        ReflectionTestUtils.setField(loan, "summary", mock(LoanSummary.class));
        ReflectionTestUtils.setField(loan, "loanTermVariations", new ArrayList<LoanTermVariations>());
        ReflectionTestUtils.setField(loan, "charges", new HashSet<LoanCharge>());
        ReflectionTestUtils.setField(loan, "loanTransactions", new ArrayList<LoanTransaction>());

        if (scheduleType == LoanScheduleType.CUMULATIVE && interestMethod == InterestMethod.DECLINING_BALANCE) {
            final HolidayDetailDTO holidayDetailDTO = new HolidayDetailDTO(false, List.<Holiday>of(),
                    new WorkingDays("FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,TU,WE,TH,FR,SA,SU", 1, false, false));
            final ScheduleGeneratorDTO dto = new ScheduleGeneratorDTO(null, USD_DATA, null, holidayDetailDTO, null, null,
                    firstRepaymentDate, null, 0L, null, null, null, false, 30, false, false, false, false, false);
            final LoanApplicationTerms terms = new LoanTermVariationsMapper().constructLoanApplicationTerms(dto, loan);
            ReflectionTestUtils.setField(terms, "useFixed30DayPartialPeriod", useFixed30DayPartialPeriod);

            final LoanScheduleModel model = scheduleGenerator.generate(MoneyHelper.getMathContext(), terms, new HashSet<>(),
                    holidayDetailDTO);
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
        } else {
            // Simple schedule for negative tests (PROGRESSIVE or FLAT)
            final List<LoanRepaymentScheduleInstallment> installments = new ArrayList<>();
            final BigDecimal perInstPrincipal = principal.divide(BigDecimal.valueOf(numberOfRepayments), 2, RoundingMode.HALF_EVEN);
            LocalDate from = disbursementDate;
            for (int i = 1; i <= numberOfRepayments; i++) {
                final LocalDate due = firstRepaymentDate.plusMonths(i - 1);
                installments.add(new LoanRepaymentScheduleInstallment(loan, i, from, due, perInstPrincipal, new BigDecimal("100.00"),
                        BigDecimal.ZERO, BigDecimal.ZERO, false, Set.of()));
                from = due;
            }
            ReflectionTestUtils.setField(loan, "repaymentScheduleInstallments", installments);
            loan.updateLoanScheduleDependentDerivedFields();
        }

        if (interestRecalculationEnabled) {
            ReflectionTestUtils.setField(detail, "isInterestRecalculationEnabled", true);
        }

        return loan;
    }

    private void markInstallmentPaid(final LoanRepaymentScheduleInstallment inst, final LocalDate paidDate) {
        if (inst.getPrincipal(USD).isGreaterThanZero()) {
            inst.payPrincipalComponent(paidDate, inst.getPrincipal(USD));
        }
        if (inst.getInterestCharged(USD).isGreaterThanZero()) {
            inst.payInterestComponent(paidDate, inst.getInterestCharged(USD));
        }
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
                .map(i -> i.getPrincipal(USD).getAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal sumInterest(final Loan loan) {
        return loan.getRepaymentScheduleInstallments().stream().filter(i -> !i.isDownPayment() && !i.isAdditional() && !i.isReAged())
                .map(LoanRepaymentScheduleInstallment::getInterestCharged).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private LoanCharge createInstallmentFeeCharge(final Loan loan, final ChargeCalculationType calcType, final BigDecimal amountOrPct) {
        final Charge chargeDef = mock(Charge.class);
        lenient().when(chargeDef.getId()).thenReturn(10L);
        lenient().when(chargeDef.getCurrencyCode()).thenReturn("USD");

        final LoanCharge lc = new LoanCharge();
        ReflectionTestUtils.setField(lc, "loan", loan);
        ReflectionTestUtils.setField(lc, "charge", chargeDef);
        ReflectionTestUtils.setField(lc, "chargeTime", ChargeTimeType.INSTALMENT_FEE.getValue());
        ReflectionTestUtils.setField(lc, "chargeCalculation", calcType.getValue());
        ReflectionTestUtils.setField(lc, "chargePaymentMode", ChargePaymentMode.REGULAR.getValue());
        ReflectionTestUtils.setField(lc, "amountOrPercentage", amountOrPct);
        ReflectionTestUtils.setField(lc, "active", true);
        ReflectionTestUtils.setField(lc, "penaltyCharge", false);

        final Set<LoanInstallmentCharge> lics = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (final LoanRepaymentScheduleInstallment inst : loan.getRepaymentScheduleInstallments()) {
            final LoanInstallmentCharge lic = new LoanInstallmentCharge(amountOrPct, lc, inst);
            lics.add(lic);
            inst.getInstallmentCharges().add(lic);
            total = total.add(amountOrPct);
        }
        ReflectionTestUtils.setField(lc, "loanInstallmentCharge", lics);
        ReflectionTestUtils.setField(lc, "amount", total);
        ReflectionTestUtils.setField(lc, "amountOutstanding", total);
        return lc;
    }

    private LoanCharge createOverduePenaltyCharge(final Loan loan, final LoanRepaymentScheduleInstallment inst, final BigDecimal amount,
            final boolean paid) {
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
        ReflectionTestUtils.setField(lc, "amountPaid", paid ? amount : BigDecimal.ZERO);
        ReflectionTestUtils.setField(lc, "amountOutstanding", paid ? BigDecimal.ZERO : amount);
        ReflectionTestUtils.setField(lc, "paid", paid);
        ReflectionTestUtils.setField(lc, "penaltyCharge", true);
        ReflectionTestUtils.setField(lc, "active", true);
        ReflectionTestUtils.setField(lc, "dueDate", inst.getDueDate());
        final LoanOverdueInstallmentCharge oic = new LoanOverdueInstallmentCharge(lc, inst, 1);
        ReflectionTestUtils.setField(lc, "overdueInstallmentCharge", oic);
        return lc;
    }

    private LoanCharge createSpecifiedDueDateCharge(final Loan loan, final LocalDate dueDate, final BigDecimal amount) {
        final Charge chargeDef = mock(Charge.class);
        lenient().when(chargeDef.getId()).thenReturn(30L);
        lenient().when(chargeDef.getCurrencyCode()).thenReturn("USD");

        final LoanCharge lc = new LoanCharge();
        ReflectionTestUtils.setField(lc, "loan", loan);
        ReflectionTestUtils.setField(lc, "charge", chargeDef);
        ReflectionTestUtils.setField(lc, "chargeTime", ChargeTimeType.SPECIFIED_DUE_DATE.getValue());
        ReflectionTestUtils.setField(lc, "chargeCalculation", ChargeCalculationType.FLAT.getValue());
        ReflectionTestUtils.setField(lc, "chargePaymentMode", ChargePaymentMode.REGULAR.getValue());
        ReflectionTestUtils.setField(lc, "amountOrPercentage", amount);
        ReflectionTestUtils.setField(lc, "amount", amount);
        ReflectionTestUtils.setField(lc, "amountOutstanding", amount);
        ReflectionTestUtils.setField(lc, "active", true);
        ReflectionTestUtils.setField(lc, "dueDate", dueDate);
        return lc;
    }

    private void addChargeToLoan(final Loan loan, final LoanCharge charge) {
        @SuppressWarnings("unchecked")
        final Set<LoanCharge> charges = (Set<LoanCharge>) ReflectionTestUtils.getField(loan, "charges");
        charges.add(charge);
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
}
