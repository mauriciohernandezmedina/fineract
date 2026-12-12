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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ExternalIdFactory;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.holiday.domain.Holiday;
import org.apache.fineract.organisation.monetary.data.CurrencyData;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.monetary.mapper.CurrencyMapper;
import org.apache.fineract.organisation.workingdays.domain.WorkingDays;
import org.apache.fineract.portfolio.accountdetails.domain.AccountType;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.common.domain.DaysInMonthType;
import org.apache.fineract.portfolio.common.domain.DaysInYearCustomStrategyType;
import org.apache.fineract.portfolio.common.domain.DaysInYearType;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.fund.domain.Fund;
import org.apache.fineract.portfolio.loanaccount.data.HolidayDetailDTO;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanChargeOffBehaviour;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanStatus;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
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
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountActivationMode;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountInstallment;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligation;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountObligationStatus;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountPrepaymentStrategy;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountScheduleCalculator;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanChargeValidator;
import org.apache.fineract.portfolio.loanaccount.service.LoanBalanceService;
import org.apache.fineract.portfolio.loanproduct.domain.AmortizationMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestRecalculationCompoundingMethod;
import org.apache.fineract.portfolio.loanproduct.domain.LoanPreCloseInterestCalculationStrategy;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProduct;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.apache.fineract.portfolio.loanproduct.domain.RecalculationFrequencyType;
import org.apache.fineract.portfolio.loanproduct.domain.RepaymentStartDateType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class LoanRediscountFixed30DayPartialPeriodTest {

    private static final MonetaryCurrency USD = new MonetaryCurrency("USD", 2, null);
    private static final CurrencyData USD_DATA = new CurrencyData("USD", "US Dollar", 2, 1, "$", "USD");
    private static final BigDecimal PRINCIPAL = new BigDecimal("10000.00");
    private static final BigDecimal CLIENT_RATE = new BigDecimal("12.000000");
    private static final BigDecimal FUNDING_RATE = new BigDecimal("7.200000");

    private LoanRediscountScheduleCalculator calculator;
    private CumulativeDecliningBalanceInterestLoanScheduleGenerator scheduleGenerator;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 1, 20))));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        calculator = new LoanRediscountScheduleCalculator();
        CurrencyMapper currencyMapper = mock(CurrencyMapper.class);
        lenient().when(currencyMapper.map(any(MonetaryCurrency.class))).thenReturn(USD_DATA);
        scheduleGenerator = new CumulativeDecliningBalanceInterestLoanScheduleGenerator(new DefaultScheduledDateGenerator(),
                new DefaultPaymentPeriodsInOneYearCalculator(), mock(LoanTransactionRepository.class), currencyMapper);
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void shouldPreserveLegacyBehaviorWhenFlagIsDisabled() {
        Loan loan = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, false);
        assertEquals(12, loan.getRepaymentScheduleInstallments().size());

        LoanRediscountObligation obligation = createObligation(loan, LocalDate.of(2026, 1, 15), PRINCIPAL, FUNDING_RATE);
        List<LoanRediscountInstallment> mirror = calculator.buildInitialMirrorInstallments(loan, obligation, FUNDING_RATE);

        assertEquals(12, mirror.size());
        // Legacy behavior ignores partial period fraction on mirror schedule: inst 1 gets full monthly interest (60.00)
        BigDecimal expectedPmt = calculator.calculateLevelPayment(PRINCIPAL, new BigDecimal("0.006"), 12, 2);
        assertEquals(0, new BigDecimal("60.00").compareTo(mirror.get(0).getInterestCharged()));
        assertEquals(0, expectedPmt.compareTo(mirror.get(0).getTotalDue()));
        assertEquals(0, PRINCIPAL.compareTo(sumPrincipal(mirror)));
    }

    @Test
    void shouldBuild13InstallmentMirrorScheduleForJan15ToJan31WithFixed30DayRule() {
        Loan loan = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        // Client schedule: 13 installments (1 partial interest-only + 12 amortizing)
        assertEquals(13, loan.getRepaymentScheduleInstallments().size());
        assertTrue(loan.getRepaymentScheduleInstallments().get(0).getPrincipal(USD).isZero());

        LoanRediscountObligation obligation = createObligation(loan, LocalDate.of(2026, 1, 15), PRINCIPAL, FUNDING_RATE);
        List<LoanRediscountInstallment> mirror = calculator.buildInitialMirrorInstallments(loan, obligation, FUNDING_RATE);

        assertEquals(13, mirror.size());

        // Installment 1 (15 Jan -> 31 Jan = 15 commercial days): principal = 0.00, interest = 10000 * 0.006 * 15 / 30 =
        // 30.00
        LoanRediscountInstallment inst1 = mirror.get(0);
        assertEquals(0, BigDecimal.ZERO.compareTo(inst1.getPrincipalAmount()));
        assertEquals(0, new BigDecimal("30.00").compareTo(inst1.getInterestCharged()));

        // Installments 2..13: exact 12-month PMT at 7.20%, full-month 31 Jan -> 28 Feb gets 60.00 (NOT 28/30 = 56.00)
        BigDecimal expected12MonthPmt = calculator.calculateLevelPayment(PRINCIPAL, new BigDecimal("0.006"), 12, 2);
        LoanRediscountInstallment inst2 = mirror.get(1);
        assertEquals(LocalDate.of(2026, 1, 31), inst2.getFromDate());
        assertEquals(LocalDate.of(2026, 2, 28), inst2.getDueDate());
        assertEquals(0, new BigDecimal("60.00").compareTo(inst2.getInterestCharged()));
        assertEquals(0, expected12MonthPmt.compareTo(inst2.getTotalDue()));

        for (int i = 1; i < 12; i++) {
            assertEquals(0, expected12MonthPmt.compareTo(mirror.get(i).getTotalDue()),
                    "Installment " + (i + 1) + " should match exact 12-month PMT " + expected12MonthPmt);
        }
        assertEquals(0, PRINCIPAL.compareTo(sumPrincipal(mirror)));
    }

    @Test
    void shouldComputeFebPartialPeriodsForNonLeapAndLeapYears() {
        // Non-leap 2026: 15 Feb -> 28 Feb (d1=15, d2=30 -> 15 commercial days) -> 10000 * 0.006 * 15 / 30 = 30.00
        Loan nonLeapLoan = buildLoanWithRealClientSchedule(LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 28), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        LoanRediscountObligation nonLeapObligation = createObligation(nonLeapLoan, LocalDate.of(2026, 2, 15), PRINCIPAL, FUNDING_RATE);
        List<LoanRediscountInstallment> nonLeapMirror = calculator.buildInitialMirrorInstallments(nonLeapLoan, nonLeapObligation,
                FUNDING_RATE);

        assertEquals(13, nonLeapMirror.size());
        assertEquals(0, BigDecimal.ZERO.compareTo(nonLeapMirror.get(0).getPrincipalAmount()));
        assertEquals(0, new BigDecimal("30.00").compareTo(nonLeapMirror.get(0).getInterestCharged()),
                "Expected 30.00 but got " + nonLeapMirror.get(0).getInterestCharged() + " for " + nonLeapMirror.get(0).getFromDate()
                        + " -> " + nonLeapMirror.get(0).getDueDate());
        assertEquals(0, PRINCIPAL.compareTo(sumPrincipal(nonLeapMirror)));

        // Leap 2028: 15 Feb -> 29 Feb (d1=15, d2=30 -> 15 commercial days) -> 10000 * 0.006 * 15 / 30 = 30.00
        Loan leapLoan = buildLoanWithRealClientSchedule(LocalDate.of(2028, 2, 15), LocalDate.of(2028, 2, 29), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        LoanRediscountObligation leapObligation = createObligation(leapLoan, LocalDate.of(2028, 2, 15), PRINCIPAL, FUNDING_RATE);
        List<LoanRediscountInstallment> leapMirror = calculator.buildInitialMirrorInstallments(leapLoan, leapObligation, FUNDING_RATE);

        assertEquals(13, leapMirror.size());
        assertEquals(0, BigDecimal.ZERO.compareTo(leapMirror.get(0).getPrincipalAmount()));
        assertEquals(0, new BigDecimal("30.00").compareTo(leapMirror.get(0).getInterestCharged()));
        assertEquals(0, PRINCIPAL.compareTo(sumPrincipal(leapMirror)));
    }

    @Test
    void shouldMatchRealWorldFundeviLoan2RediscountMirrorSchedule() {
        // Real Fundevi loan #2: principal 856,185.12, 06 Feb 2025 -> 28 Feb 2025 (d1=6, d2=30 -> 24/30)
        // Client rate = 7.00% (partial = 3,995.53), Funding rate = 5.50% (partial = 3,139.35, full month = 3,924.18)
        BigDecimal principal = new BigDecimal("856185.12");
        BigDecimal clientRate = new BigDecimal("7.000000");
        BigDecimal fundingRate = new BigDecimal("5.500000");

        Loan loan = buildLoanWithRealClientSchedule(principal, clientRate, fundingRate, LocalDate.of(2025, 2, 6), LocalDate.of(2025, 2, 28),
                12, InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        assertEquals(13, loan.getRepaymentScheduleInstallments().size());
        assertEquals(0, BigDecimal.ZERO.compareTo(loan.getRepaymentScheduleInstallments().get(0).getPrincipal(USD).getAmount()));
        assertEquals(0,
                new BigDecimal("3995.53").compareTo(loan.getRepaymentScheduleInstallments().get(0).getInterestCharged(USD).getAmount()));

        LoanRediscountObligation obligation = createObligation(loan, LocalDate.of(2025, 2, 6), principal, fundingRate);
        List<LoanRediscountInstallment> mirror = calculator.buildInitialMirrorInstallments(loan, obligation, fundingRate);

        assertEquals(13, mirror.size());
        // Installment 1 (06 Feb 2025 -> 28 Feb 2025): principal = 0.00, interest = 3,139.35
        LoanRediscountInstallment inst1 = mirror.get(0);
        assertEquals(LocalDate.of(2025, 2, 6), inst1.getFromDate());
        assertEquals(LocalDate.of(2025, 2, 28), inst1.getDueDate());
        assertEquals(0, BigDecimal.ZERO.compareTo(inst1.getPrincipalAmount()));
        assertEquals(0, new BigDecimal("3139.35").compareTo(inst1.getInterestCharged()),
                "Expected 3139.35 but got " + inst1.getInterestCharged());

        // Installment 2 (28 Feb 2025 -> 28 Mar 2025, seed=28): full month = 856,185.12 * 0.055 / 12 = 3,924.18
        LoanRediscountInstallment inst2 = mirror.get(1);
        assertEquals(LocalDate.of(2025, 2, 28), inst2.getFromDate());
        assertEquals(LocalDate.of(2025, 3, 28), inst2.getDueDate());
        assertEquals(0, new BigDecimal("3924.18").compareTo(inst2.getInterestCharged()),
                "Expected 3924.18 but got " + inst2.getInterestCharged());
        assertEquals(0, principal.compareTo(sumPrincipal(mirror)));
    }

    @Test
    void shouldAchieveExactParityBetweenSameAsRepaymentPeriodAndDaily30_360() {
        Loan sameAsPeriodLoan = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        Loan dailyLoan = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.DAILY, false, true);

        LocalDate[][] datePairs = new LocalDate[][] { { LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31) },
                { LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28) }, { LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31) },
                { LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 28) }, { LocalDate.of(2028, 2, 15), LocalDate.of(2028, 2, 29) },
                { LocalDate.of(2026, 1, 25), LocalDate.of(2026, 2, 28) }, { LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 28) },
                { LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 29) }, { LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 30) },
                { LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 31) } };
        BigDecimal[] expectedInterests = new BigDecimal[] { new BigDecimal("30.00"), new BigDecimal("60.00"), new BigDecimal("60.00"),
                new BigDecimal("30.00"), new BigDecimal("30.00"), new BigDecimal("70.00"), new BigDecimal("56.00"), new BigDecimal("58.00"),
                new BigDecimal("60.00"), new BigDecimal("60.00") };

        for (int i = 0; i < datePairs.length; i++) {
            BigDecimal sameAsInterest = calculator.calculateInstallmentInterest(sameAsPeriodLoan, PRINCIPAL, FUNDING_RATE, datePairs[i][0],
                    datePairs[i][1]);
            BigDecimal dailyInterest = calculator.calculateInstallmentInterest(dailyLoan, PRINCIPAL, FUNDING_RATE, datePairs[i][0],
                    datePairs[i][1]);
            assertEquals(0, expectedInterests[i].compareTo(sameAsInterest),
                    "SAME_AS_REPAYMENT_PERIOD mismatch for " + datePairs[i][0] + " -> " + datePairs[i][1]);
            assertEquals(0, sameAsInterest.compareTo(dailyInterest),
                    "DAILY parity mismatch for " + datePairs[i][0] + " -> " + datePairs[i][1]);
        }
    }

    @Test
    void shouldRecalculateRateChangePreservingPendingPartialInterestOnlyInstallment() {
        Loan loan = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        LoanRediscountObligation obligation = createObligation(loan, LocalDate.of(2026, 1, 15), PRINCIPAL, FUNDING_RATE);
        obligation.setInstallments(new ArrayList<>(calculator.buildInitialMirrorInstallments(loan, obligation, FUNDING_RATE)));

        // Change funding rate from 7.20% to 9.00% (0.75%/mo) from installment 1 while installment 1 is still pending
        BigDecimal newRate = new BigDecimal("9.000000");
        obligation.setCurrentFundingRate(newRate);
        calculator.recalculateForRateChange(obligation, loan, 1, newRate);

        List<LoanRediscountInstallment> installments = obligation.getInstallments();
        assertEquals(13, installments.size());

        // Inst 1: principal remains 0.00, interest = 10000 * 0.0075 * 15 / 30 = 37.50, still open
        LoanRediscountInstallment inst1 = installments.get(0);
        assertFalse(inst1.isObligationsMet());
        assertEquals(0, BigDecimal.ZERO.compareTo(inst1.getPrincipalAmount()));
        assertEquals(0, new BigDecimal("37.50").compareTo(inst1.getInterestCharged()),
                "Expected 37.50 but got " + inst1.getInterestCharged() + " for " + inst1.getFromDate() + " -> " + inst1.getDueDate());

        // Inst 2..13: exact 12-month PMT at 9.00%, inst 2 (31 Jan -> 28 Feb) interest = 75.00
        BigDecimal expectedPmtAt9 = calculator.calculateLevelPayment(PRINCIPAL, new BigDecimal("0.0075"), 12, 2);
        assertEquals(0, new BigDecimal("75.00").compareTo(installments.get(1).getInterestCharged()));
        for (int i = 1; i < 12; i++) {
            assertEquals(0, expectedPmtAt9.compareTo(installments.get(i).getTotalDue()),
                    "Installment " + (i + 1) + " should match 12-month PMT at 9.00%");
        }
        assertEquals(0, PRINCIPAL.compareTo(sumPrincipal(installments)));
    }

    @Test
    void shouldPreservePendingPartialInstallmentAcrossAllPrepaymentStrategies() {
        BigDecimal prepaidPrincipal = new BigDecimal("2000.00");
        BigDecimal newOutstanding = new BigDecimal("8000.00");
        BigDecimal expectedInst1Interest = new BigDecimal("24.00"); // 8000 * 0.006 * 15 / 30
        BigDecimal original12MonthPmt = calculator.calculateLevelPayment(PRINCIPAL, new BigDecimal("0.006"), 12, 2);

        // 1. REDUCE_TERM
        Loan loanReduceTerm = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        LoanRediscountObligation obReduceTerm = createObligation(loanReduceTerm, LocalDate.of(2026, 1, 15), PRINCIPAL, FUNDING_RATE);
        obReduceTerm
                .setInstallments(new ArrayList<>(calculator.buildInitialMirrorInstallments(loanReduceTerm, obReduceTerm, FUNDING_RATE)));
        obReduceTerm.setPrincipalPaid(prepaidPrincipal);
        obReduceTerm.setPrincipalOutstanding(newOutstanding);

        calculator.recalculateAfterPrepayment(obReduceTerm, loanReduceTerm, prepaidPrincipal, LoanRediscountPrepaymentStrategy.REDUCE_TERM);

        LoanRediscountInstallment rtInst1 = obReduceTerm.getInstallments().get(0);
        assertFalse(rtInst1.isObligationsMet());
        assertEquals(0, BigDecimal.ZERO.compareTo(rtInst1.getPrincipalAmount()));
        assertEquals(0, expectedInst1Interest.compareTo(rtInst1.getInterestCharged()), "Expected " + expectedInst1Interest + " but got "
                + rtInst1.getInterestCharged() + " for " + rtInst1.getFromDate() + " -> " + rtInst1.getDueDate());
        assertEquals(0, newOutstanding.compareTo(sumPrincipalOutstanding(obReduceTerm.getInstallments())));
        // Amortizing installments preserve original 12-month PMT and close trailing installments
        assertEquals(0, original12MonthPmt.compareTo(obReduceTerm.getInstallments().get(1).getTotalDue()));
        assertTrue(obReduceTerm.getInstallments().get(12).isObligationsMet());

        // 2. REDUCE_INSTALLMENT
        Loan loanReduceInst = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        LoanRediscountObligation obReduceInst = createObligation(loanReduceInst, LocalDate.of(2026, 1, 15), PRINCIPAL, FUNDING_RATE);
        obReduceInst
                .setInstallments(new ArrayList<>(calculator.buildInitialMirrorInstallments(loanReduceInst, obReduceInst, FUNDING_RATE)));
        obReduceInst.setPrincipalPaid(prepaidPrincipal);
        obReduceInst.setPrincipalOutstanding(newOutstanding);

        calculator.recalculateAfterPrepayment(obReduceInst, loanReduceInst, prepaidPrincipal,
                LoanRediscountPrepaymentStrategy.REDUCE_INSTALLMENT);

        LoanRediscountInstallment riInst1 = obReduceInst.getInstallments().get(0);
        assertFalse(riInst1.isObligationsMet());
        assertEquals(0, BigDecimal.ZERO.compareTo(riInst1.getPrincipalAmount()));
        assertEquals(0, expectedInst1Interest.compareTo(riInst1.getInterestCharged()));
        assertEquals(0, newOutstanding.compareTo(sumPrincipalOutstanding(obReduceInst.getInstallments())));
        BigDecimal expectedReduced12MonthPmt = calculator.calculateLevelPayment(newOutstanding, new BigDecimal("0.006"), 12, 2);
        for (int i = 1; i < 12; i++) {
            assertFalse(obReduceInst.getInstallments().get(i).isObligationsMet());
            assertEquals(0, expectedReduced12MonthPmt.compareTo(obReduceInst.getInstallments().get(i).getTotalDue()));
        }

        // 3. SYNC_CLIENT_SCHEDULE
        Loan loanSync = buildLoanWithRealClientSchedule(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 12,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);
        LoanRediscountObligation obSync = createObligation(loanSync, LocalDate.of(2026, 1, 15), PRINCIPAL, FUNDING_RATE);
        obSync.setInstallments(new ArrayList<>(calculator.buildInitialMirrorInstallments(loanSync, obSync, FUNDING_RATE)));
        obSync.setPrincipalPaid(prepaidPrincipal);
        obSync.setPrincipalOutstanding(newOutstanding);

        // Simulate client schedule scaled to 8,000.00 across installments 2..13 while installment 1 stays interest-only
        // (0 principal)
        BigDecimal remainingClient = newOutstanding;
        BigDecimal perInst = new BigDecimal("666.67");
        for (int i = 1; i < 13; i++) {
            BigDecimal instP = (i == 12) ? remainingClient : perInst;
            loanSync.getRepaymentScheduleInstallments().get(i).setPrincipal(instP);
            remainingClient = remainingClient.subtract(instP);
        }

        calculator.recalculateAfterPrepayment(obSync, loanSync, prepaidPrincipal, LoanRediscountPrepaymentStrategy.SYNC_CLIENT_SCHEDULE);

        LoanRediscountInstallment syncInst1 = obSync.getInstallments().get(0);
        assertFalse(syncInst1.isObligationsMet(), "Pending interest-only installment 1 must NOT be prematurely closed");
        assertEquals(0, BigDecimal.ZERO.compareTo(syncInst1.getPrincipalAmount()));
        assertEquals(0, expectedInst1Interest.compareTo(syncInst1.getInterestCharged()));
        assertEquals(0, newOutstanding.compareTo(sumPrincipalOutstanding(obSync.getInstallments())));
        // Inst 2 (31 Jan -> 28 Feb) on 8,000.00 at 0.60%/mo = 48.00
        assertEquals(0, new BigDecimal("48.00").compareTo(obSync.getInstallments().get(1).getInterestCharged()));
    }

    private Loan buildLoanWithRealClientSchedule(final LocalDate disbursementDate, final LocalDate firstRepaymentDate,
            final int numberOfRepayments, final InterestCalculationPeriodMethod calcMethod, final boolean allowPartialPeriod,
            final boolean useFixed30DayPartialPeriod) {
        return buildLoanWithRealClientSchedule(PRINCIPAL, CLIENT_RATE, FUNDING_RATE, disbursementDate, firstRepaymentDate,
                numberOfRepayments, calcMethod, allowPartialPeriod, useFixed30DayPartialPeriod);
    }

    private Loan buildLoanWithRealClientSchedule(final BigDecimal principal, final BigDecimal clientRate, final BigDecimal fundingRate,
            final LocalDate disbursementDate, final LocalDate firstRepaymentDate, final int numberOfRepayments,
            final InterestCalculationPeriodMethod calcMethod, final boolean allowPartialPeriod, final boolean useFixed30DayPartialPeriod) {
        LoanProductRelatedDetail detail = new LoanProductRelatedDetail(USD, principal, clientRate, PeriodFrequencyType.YEARS, clientRate,
                InterestMethod.DECLINING_BALANCE, calcMethod, allowPartialPeriod, useFixed30DayPartialPeriod, 1, PeriodFrequencyType.MONTHS,
                numberOfRepayments, 0, 0, 0, 0, AmortizationMethod.EQUAL_INSTALLMENTS, BigDecimal.ZERO, 0,
                DaysInMonthType.DAYS_30.getValue(), DaysInYearType.DAYS_360.getValue(), false, false, false, null, false,
                LoanScheduleType.CUMULATIVE, LoanScheduleProcessingType.HORIZONTAL, 0, false, List.of(), LoanChargeOffBehaviour.REGULAR,
                false, DaysInYearCustomStrategyType.FULL_LEAP_YEAR, false, null, null, null, null, false, null, null, null, false);

        LoanProduct product = mock(LoanProduct.class);
        lenient().when(product.getId()).thenReturn(1L);
        lenient().when(product.getLoanProductRelatedDetail()).thenReturn(detail);
        lenient().when(product.isRediscounted()).thenReturn(true);
        lenient().when(product.getRediscountFundingRate()).thenReturn(fundingRate);

        Client client = mock(Client.class);
        Fund fund = mock(Fund.class);
        lenient().when(fund.getId()).thenReturn(2L);

        Loan loan = Loan.newIndividualLoanApplication("LN-RD-30", client, AccountType.INDIVIDUAL, product, fund, null, null,
                new InterestPrincipalPenaltyFeesOrderLoanRepaymentScheduleTransactionProcessor(mock(ExternalIdFactory.class),
                        mock(LoanChargeValidator.class), mock(LoanBalanceService.class)),
                detail, Set.of(), Set.of(), null, List.of(), null, false, false, null, List.of(), null, ExternalId.empty(),
                mock(LoanApplicationTerms.class), false, disbursementDate, false);
        ReflectionTestUtils.setField(loan, "id", 1L);
        ReflectionTestUtils.setField(loan, "loanStatus", LoanStatus.ACTIVE);
        ReflectionTestUtils.setField(loan, "termFrequency", numberOfRepayments);
        ReflectionTestUtils.setField(loan, "termPeriodFrequencyType", PeriodFrequencyType.MONTHS);
        ReflectionTestUtils.setField(loan, "repaymentStartDateType", RepaymentStartDateType.DISBURSEMENT_DATE);
        ReflectionTestUtils.setField(loan, "expectedDisbursementDate", disbursementDate);
        ReflectionTestUtils.setField(loan, "actualDisbursementDate", disbursementDate);
        ReflectionTestUtils.setField(loan, "expectedFirstRepaymentOnDate", firstRepaymentDate);
        ReflectionTestUtils.setField(loan, "approvedPrincipal", principal);
        ReflectionTestUtils.setField(loan, "netDisbursalAmount", principal);
        ReflectionTestUtils.setField(loan, "loanTermVariations", new ArrayList<LoanTermVariations>());
        loan.setRediscounted(true);
        loan.setRediscountFundingRate(fundingRate);

        HolidayDetailDTO holidayDetail = new HolidayDetailDTO(false, List.<Holiday>of(),
                new WorkingDays("FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,TU,WE,TH,FR,SA,SU", 1, false, false));
        LoanApplicationTerms terms = LoanApplicationTerms.assembleFrom(USD_DATA, detail.getNumberOfRepayments(),
                detail.getRepaymentPeriodFrequencyType(), null, null, disbursementDate, firstRepaymentDate, firstRepaymentDate,
                Money.zero(USD), detail, false, null, Collections.emptyList(), null, disbursementDate, BigDecimal.ZERO, null,
                RecalculationFrequencyType.INVALID, null, InterestRecalculationCompoundingMethod.NONE, null,
                RecalculationFrequencyType.INVALID, LoanPreCloseInterestCalculationStrategy.TILL_PRE_CLOSURE_DATE, null, null,
                detail.getPrincipal().getAmount(), detail.getAnnualNominalInterestRate(), Collections.emptyList(), null, null, false,
                holidayDetail, false, false, false, null, false, RepaymentStartDateType.DISBURSEMENT_DATE, disbursementDate, false);

        LoanScheduleModel model = scheduleGenerator.generate(MoneyHelper.getMathContext(), terms, new HashSet<>(), holidayDetail);
        List<LoanRepaymentScheduleInstallment> clientInstallments = new ArrayList<>();
        for (LoanScheduleModelPeriod period : model.getPeriods()) {
            if (period.isRepaymentPeriod()) {
                clientInstallments.add(new LoanRepaymentScheduleInstallment(loan, period.periodNumber(), period.periodFromDate(),
                        period.periodDueDate(), period.principalDue(), period.interestDue(), period.feeChargesDue(),
                        period.penaltyChargesDue(), false, Set.of()));
            }
        }
        ReflectionTestUtils.setField(loan, "repaymentScheduleInstallments", clientInstallments);
        return loan;
    }

    private LoanRediscountObligation createObligation(final Loan loan, final LocalDate activatedOnDate, final BigDecimal principal,
            final BigDecimal fundingRate) {
        return LoanRediscountObligation.createNew(loan, loan.getFund(), LoanRediscountObligationStatus.ACTIVE,
                LoanRediscountActivationMode.SIMULTANEOUS, activatedOnDate, principal, fundingRate);
    }

    private BigDecimal sumPrincipal(final List<LoanRediscountInstallment> installments) {
        return installments.stream().map(LoanRediscountInstallment::getPrincipalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal sumPrincipalOutstanding(final List<LoanRediscountInstallment> installments) {
        return installments.stream().map(LoanRediscountInstallment::getPrincipalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
