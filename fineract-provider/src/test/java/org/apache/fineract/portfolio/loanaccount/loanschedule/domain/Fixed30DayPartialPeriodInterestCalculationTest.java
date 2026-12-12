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
package org.apache.fineract.portfolio.loanaccount.loanschedule.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.holiday.domain.Holiday;
import org.apache.fineract.organisation.monetary.data.CurrencyData;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.organisation.monetary.mapper.CurrencyMapper;
import org.apache.fineract.organisation.workingdays.domain.WorkingDays;
import org.apache.fineract.portfolio.common.domain.DaysInMonthType;
import org.apache.fineract.portfolio.common.domain.DaysInYearCustomStrategyType;
import org.apache.fineract.portfolio.common.domain.DaysInYearType;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.loanaccount.data.HolidayDetailDTO;
import org.apache.fineract.portfolio.loanaccount.domain.LoanChargeOffBehaviour;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionRepository;
import org.apache.fineract.portfolio.loanproduct.domain.AmortizationMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestRecalculationCompoundingMethod;
import org.apache.fineract.portfolio.loanproduct.domain.LoanPreCloseInterestCalculationStrategy;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.apache.fineract.portfolio.loanproduct.domain.RecalculationFrequencyType;
import org.apache.fineract.portfolio.loanproduct.domain.RepaymentStartDateType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class Fixed30DayPartialPeriodInterestCalculationTest {

    private static final CurrencyData USD_DATA = new CurrencyData("USD", "US Dollar", 2, 0, "$", "USD");
    private static final MonetaryCurrency USD = new MonetaryCurrency("USD", 2, null);
    private static final BigDecimal PRINCIPAL_10000 = new BigDecimal("10000.00");
    private static final BigDecimal RATE_12_ANNUAL = new BigDecimal("12.00");

    private CumulativeDecliningBalanceInterestLoanScheduleGenerator scheduleGenerator;
    private DefaultPaymentPeriodsInOneYearCalculator periodsInYearCalculator;
    private HolidayDetailDTO holidayDetailDTO;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 1, 15))));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        CurrencyMapper currencyMapper = mock(CurrencyMapper.class);
        lenient().when(currencyMapper.map(any(MonetaryCurrency.class))).thenReturn(USD_DATA);

        periodsInYearCalculator = new DefaultPaymentPeriodsInOneYearCalculator();
        scheduleGenerator = new CumulativeDecliningBalanceInterestLoanScheduleGenerator(new DefaultScheduledDateGenerator(),
                periodsInYearCalculator, mock(LoanTransactionRepository.class), currencyMapper);

        WorkingDays workingDays = new WorkingDays("FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,TU,WE,TH,FR,SA,SU", 1, false, false);
        holidayDetailDTO = new HolidayDetailDTO(false, List.<Holiday>of(), workingDays);
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    // =========================================================================
    // CAPA 1: No-Regression with useFixed30DayPartialPeriod = false
    // =========================================================================

    @Test
    void shouldPreserveNativeFractionAndInstallmentCountWhenFlagIsFalse_Jan15ToJan31() {
        LocalDate disbursementDate = LocalDate.of(2026, 1, 15);
        LocalDate firstRepaymentDate = LocalDate.of(2026, 1, 31);

        LoanApplicationTerms terms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, firstRepaymentDate,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, false, null);

        assertFalse(terms.isUseFixed30DayPartialPeriod());
        assertFalse(terms.isShortInitialPartialPeriodApplied());
        assertEquals(12, terms.getNumberOfRepayments());

        BigDecimal fraction = terms.calculatePeriodsBetweenDates(disbursementDate, firstRepaymentDate);
        assertEquals(16.0 / 31.0, fraction.doubleValue(), 1e-9);

        LoanScheduleModel schedule = generateSchedule(terms);
        List<LoanScheduleModelPeriod> installments = repaymentPeriods(schedule);

        assertEquals(12, installments.size(), "Flag=false must not add an extra installment");
        LoanScheduleModelPeriod first = installments.get(0);
        assertTrue(first.principalDue().compareTo(BigDecimal.ZERO) > 0, "Installment 1 must amortize principal when flag=false");
        assertMoneyEquals("51.61", first.interestDue());
        assertMoneyEquals("10000.00", sumPrincipal(installments));
    }

    @Test
    void shouldPreserveNativeFractionAndInstallmentCountWhenFlagIsFalse_Feb15ToFeb28() {
        LocalDate disbursementDate = LocalDate.of(2026, 2, 15);
        LocalDate firstRepaymentDate = LocalDate.of(2026, 2, 28);

        LoanApplicationTerms terms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, firstRepaymentDate,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, false, null);

        assertFalse(terms.isShortInitialPartialPeriodApplied());
        assertEquals(12, terms.getNumberOfRepayments());

        BigDecimal fraction = terms.calculatePeriodsBetweenDates(disbursementDate, firstRepaymentDate);
        assertEquals(13.0 / 28.0, fraction.doubleValue(), 1e-9);

        LoanScheduleModel schedule = generateSchedule(terms);
        List<LoanScheduleModelPeriod> installments = repaymentPeriods(schedule);

        assertEquals(12, installments.size());
        LoanScheduleModelPeriod first = installments.get(0);
        assertTrue(first.principalDue().compareTo(BigDecimal.ZERO) > 0);
        assertMoneyEquals("46.43", first.interestDue());
        assertMoneyEquals("10000.00", sumPrincipal(installments));
    }

    @Test
    void shouldPreserveNativeDailyBehaviorWhenFlagIsFalse() {
        LocalDate disbursementDate = LocalDate.of(2026, 1, 15);
        LocalDate firstRepaymentDate = LocalDate.of(2026, 1, 31);

        LoanApplicationTerms terms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, firstRepaymentDate,
                InterestCalculationPeriodMethod.DAILY, false, false, null);

        LoanScheduleModel schedule = generateSchedule(terms);
        List<LoanScheduleModelPeriod> installments = repaymentPeriods(schedule);

        assertEquals(12, installments.size());
        assertTrue(installments.get(0).principalDue().compareTo(BigDecimal.ZERO) > 0);
        assertMoneyEquals("51.61", installments.get(0).interestDue());
    }

    // =========================================================================
    // CAPA 2: Mathematical Invariants & Exact Cent-Level Parity
    // =========================================================================

    @Test
    void shouldMatchExactReferenceTableAndCentLevelParityBetweenSameAsRepaymentAndDaily() {
        record Scenario(String label, LocalDate disbursementDate, LocalDate firstRepaymentDate, int expectedInstallments,
                boolean expectZeroFirstPrincipal, String expectedFirstInterest) {
        }

        List<Scenario> scenarios = List.of(
                new Scenario("Partial Jan 15 -> Jan 31 (15/30)", LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31), 13, true, "50.00"),
                new Scenario("Partial Feb 15 -> Feb 28 (15/30)", LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 28), 13, true, "50.00"),
                new Scenario("Partial Leap Feb 15 -> Feb 29 (2028, 15/30)", LocalDate.of(2028, 2, 15), LocalDate.of(2028, 2, 29), 13, true,
                        "50.00"),
                new Scenario("Partial Jan 01 -> Jan 31 (29/30)", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), 13, true, "96.67"),
                new Scenario("Full Month Jan 01 -> Feb 01", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1), 12, false, "100.00"),
                new Scenario("Full Month End Jan 31 -> Feb 28", LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28), 12, false, "100.00"),
                new Scenario("Full Month End Feb 28 -> Mar 31", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31), 12, false, "100.00"),
                new Scenario("Full Month End Feb 28 -> Mar 28 (seed=28)", LocalDate.of(2025, 2, 28), LocalDate.of(2025, 3, 28), 12, false,
                        "100.00"),
                new Scenario("Long First Period Jan 25 -> Feb 28 (35/30)", LocalDate.of(2026, 1, 25), LocalDate.of(2026, 2, 28), 12, false,
                        "116.67"));

        for (Scenario s : scenarios) {
            LoanApplicationTerms sameAsRepaymentTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, s.disbursementDate(),
                    s.firstRepaymentDate(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
            LoanApplicationTerms dailyTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, s.disbursementDate(), s.firstRepaymentDate(),
                    InterestCalculationPeriodMethod.DAILY, false, true, null);

            LoanScheduleModel sameAsSchedule = generateSchedule(sameAsRepaymentTerms);
            LoanScheduleModel dailySchedule = generateSchedule(dailyTerms);

            List<LoanScheduleModelPeriod> sameAsPeriods = repaymentPeriods(sameAsSchedule);
            List<LoanScheduleModelPeriod> dailyPeriods = repaymentPeriods(dailySchedule);

            assertEquals(s.expectedInstallments(), sameAsPeriods.size(), s.label() + " [SAME_AS_REPAYMENT] count");
            assertEquals(s.expectedInstallments(), dailyPeriods.size(), s.label() + " [DAILY] count");

            LoanScheduleModelPeriod firstSameAs = sameAsPeriods.get(0);
            LoanScheduleModelPeriod firstDaily = dailyPeriods.get(0);

            if (s.expectZeroFirstPrincipal()) {
                assertMoneyEquals("0.00", firstSameAs.principalDue(), s.label() + " [SAME_AS_REPAYMENT] first principal");
                assertMoneyEquals("0.00", firstDaily.principalDue(), s.label() + " [DAILY] first principal");
            } else {
                assertTrue(firstSameAs.principalDue().compareTo(BigDecimal.ZERO) > 0,
                        s.label() + " [SAME_AS_REPAYMENT] first principal > 0");
                assertTrue(firstDaily.principalDue().compareTo(BigDecimal.ZERO) > 0, s.label() + " [DAILY] first principal > 0");
            }

            assertMoneyEquals(s.expectedFirstInterest(), firstSameAs.interestDue(), s.label() + " [SAME_AS_REPAYMENT] first interest");
            assertMoneyEquals(s.expectedFirstInterest(), firstDaily.interestDue(), s.label() + " [DAILY] first interest");

            // Exact cent-level parity across EVERY installment between SAME_AS_REPAYMENT_PERIOD and DAILY
            for (int i = 0; i < sameAsPeriods.size(); i++) {
                assertMoneyEquals(sameAsPeriods.get(i).principalDue(), dailyPeriods.get(i).principalDue(),
                        s.label() + " installment " + (i + 1) + " principal parity");
                assertMoneyEquals(sameAsPeriods.get(i).interestDue(), dailyPeriods.get(i).interestDue(),
                        s.label() + " installment " + (i + 1) + " interest parity");
            }

            // Conservation invariants
            assertMoneyEquals("10000.00", sumPrincipal(sameAsPeriods), s.label() + " total principal conservation");
            assertMoneyEquals(sameAsSchedule.getTotalInterestCharged(), sumInterest(sameAsPeriods),
                    s.label() + " total interest conservation [SAME_AS_REPAYMENT]");
            assertMoneyEquals(dailySchedule.getTotalInterestCharged(), sumInterest(dailyPeriods),
                    s.label() + " total interest conservation [DAILY]");
            assertMoneyEquals(sameAsSchedule.getTotalInterestCharged(), dailySchedule.getTotalInterestCharged(),
                    s.label() + " total interest parity");
        }
    }

    @Test
    void shouldMatchRealWorldFundeviLoansUnderStrictCommercial30_360() {
        // Real loan #1: 750,000.00 @ 12.00% annual, 2024-12-26 -> 2024-12-31 (d1=26, d2=30 -> 4/30) = 1,000.00
        BigDecimal principal1 = new BigDecimal("750000.00");
        LoanApplicationTerms loan1SameAs = buildTerms(principal1, RATE_12_ANNUAL, 12, LocalDate.of(2024, 12, 26),
                LocalDate.of(2024, 12, 31), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
        LoanApplicationTerms loan1Daily = buildTerms(principal1, RATE_12_ANNUAL, 12, LocalDate.of(2024, 12, 26), LocalDate.of(2024, 12, 31),
                InterestCalculationPeriodMethod.DAILY, false, true, null);

        List<LoanScheduleModelPeriod> loan1SameAsPeriods = repaymentPeriods(generateSchedule(loan1SameAs));
        List<LoanScheduleModelPeriod> loan1DailyPeriods = repaymentPeriods(generateSchedule(loan1Daily));
        assertEquals(13, loan1SameAsPeriods.size());
        assertEquals(13, loan1DailyPeriods.size());
        assertMoneyEquals("0.00", loan1SameAsPeriods.get(0).principalDue());
        assertMoneyEquals("1000.00", loan1SameAsPeriods.get(0).interestDue());
        assertMoneyEquals("1000.00", loan1DailyPeriods.get(0).interestDue());
        assertMoneyEquals("750000.00", sumPrincipal(loan1SameAsPeriods));

        // Real loan #2: 856,185.12 @ 7.00% annual, 2025-02-06 -> 2025-02-28 (d1=6, d2=30 -> 24/30) = 3,995.53
        BigDecimal principal2 = new BigDecimal("856185.12");
        BigDecimal rate7 = new BigDecimal("7.00");
        LoanApplicationTerms loan2SameAs = buildTerms(principal2, rate7, 12, LocalDate.of(2025, 2, 6), LocalDate.of(2025, 2, 28),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
        LoanApplicationTerms loan2Daily = buildTerms(principal2, rate7, 12, LocalDate.of(2025, 2, 6), LocalDate.of(2025, 2, 28),
                InterestCalculationPeriodMethod.DAILY, false, true, null);

        List<LoanScheduleModelPeriod> loan2SameAsPeriods = repaymentPeriods(generateSchedule(loan2SameAs));
        List<LoanScheduleModelPeriod> loan2DailyPeriods = repaymentPeriods(generateSchedule(loan2Daily));
        assertEquals(13, loan2SameAsPeriods.size());
        assertEquals(13, loan2DailyPeriods.size());
        assertMoneyEquals("0.00", loan2SameAsPeriods.get(0).principalDue());
        assertMoneyEquals("3995.53", loan2SameAsPeriods.get(0).interestDue());
        assertMoneyEquals("3995.53", loan2DailyPeriods.get(0).interestDue());
        // Installment 2: 2025-02-28 -> 2025-03-28 (full month, seed=28) = 856,185.12 * 0.07 / 12 = 4,994.41
        assertMoneyEquals("4994.41", loan2SameAsPeriods.get(1).interestDue());
        assertMoneyEquals("4994.41", loan2DailyPeriods.get(1).interestDue());
        assertMoneyEquals("856185.12", sumPrincipal(loan2SameAsPeriods));
    }

    @Test
    void shouldConserveMoneyWithOddPrimePrincipalsAndRepeatingDecimalRates() {
        List<BigDecimal> principals = List.of(new BigDecimal("1000.01"), new BigDecimal("333.33"), new BigDecimal("17777.77"));
        List<BigDecimal> rates = List.of(new BigDecimal("11.33"), new BigDecimal("14.75"));
        List<LocalDate[]> datePairs = List.of(new LocalDate[] { LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31) },
                new LocalDate[] { LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 28) });

        for (BigDecimal principal : principals) {
            for (BigDecimal rate : rates) {
                for (LocalDate[] pair : datePairs) {
                    LoanApplicationTerms sameAsTerms = buildTerms(principal, rate, 12, pair[0], pair[1],
                            InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
                    LoanApplicationTerms dailyTerms = buildTerms(principal, rate, 12, pair[0], pair[1],
                            InterestCalculationPeriodMethod.DAILY, false, true, null);

                    LoanScheduleModel sameAsSchedule = generateSchedule(sameAsTerms);
                    LoanScheduleModel dailySchedule = generateSchedule(dailyTerms);

                    List<LoanScheduleModelPeriod> sameAsPeriods = repaymentPeriods(sameAsSchedule);
                    List<LoanScheduleModelPeriod> dailyPeriods = repaymentPeriods(dailySchedule);

                    assertEquals(13, sameAsPeriods.size());
                    assertEquals(13, dailyPeriods.size());
                    assertMoneyEquals("0.00", sameAsPeriods.get(0).principalDue());
                    assertMoneyEquals(principal, sumPrincipal(sameAsPeriods),
                            "Total principal conservation for " + principal + " @ " + rate + "%");
                    assertMoneyEquals(sameAsSchedule.getTotalInterestCharged(), sumInterest(sameAsPeriods),
                            "Total interest conservation for " + principal + " @ " + rate + "%");
                    assertMoneyEquals(sameAsSchedule.getTotalInterestCharged(), dailySchedule.getTotalInterestCharged(),
                            "Total interest parity for " + principal + " @ " + rate + "%");

                    for (int i = 0; i < sameAsPeriods.size(); i++) {
                        assertMoneyEquals(sameAsPeriods.get(i).principalDue(), dailyPeriods.get(i).principalDue(),
                                "Principal parity inst " + (i + 1));
                        assertMoneyEquals(sameAsPeriods.get(i).interestDue(), dailyPeriods.get(i).interestDue(),
                                "Interest parity inst " + (i + 1));
                    }
                }
            }
        }
    }

    // =========================================================================
    // CAPA 3: N -> N+1 Short Initial Period, Grace, Idempotency, Boundaries, Recalc
    // =========================================================================

    @Test
    void shouldProduceIdenticalStandard12MonthScheduleOnInstallments2To13AfterShortInitialPeriod() {
        LoanApplicationTerms shortInitialTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 1, 31), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
        LoanApplicationTerms standard12MonthTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 2, 28), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);

        List<LoanScheduleModelPeriod> shortPeriods = repaymentPeriods(generateSchedule(shortInitialTerms));
        List<LoanScheduleModelPeriod> standardPeriods = repaymentPeriods(generateSchedule(standard12MonthTerms));

        assertEquals(13, shortPeriods.size());
        assertEquals(12, standardPeriods.size());

        // Installment 1: short partial interest-only (15/30 = 50.00)
        assertMoneyEquals("0.00", shortPeriods.get(0).principalDue());
        assertMoneyEquals("50.00", shortPeriods.get(0).interestDue());

        // Installments 2..13 must match standard 1..12 cent-for-cent
        for (int i = 0; i < 12; i++) {
            LoanScheduleModelPeriod shifted = shortPeriods.get(i + 1);
            LoanScheduleModelPeriod std = standardPeriods.get(i);
            assertMoneyEquals(std.principalDue(), shifted.principalDue(), "Principal match at standard installment " + (i + 1));
            assertMoneyEquals(std.interestDue(), shifted.interestDue(), "Interest match at standard installment " + (i + 1));
            assertMoneyEquals(std.principalDue().add(std.interestDue()), shifted.principalDue().add(shifted.interestDue()),
                    "EMI match at standard installment " + (i + 1));
        }

        assertMoneyEquals("10000.00", sumPrincipal(shortPeriods));
    }

    @Test
    void shouldCombineShortInitialPartialPeriodWithExistingPrincipalGrace() {
        LoanApplicationTerms terms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 31),
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, 2);

        assertTrue(terms.isShortInitialPartialPeriodApplied());
        assertEquals(12, terms.getNumberOfRepayments());
        assertEquals(13, terms.fetchNumberOfRepaymentsAfterExceptions());

        List<LoanScheduleModelPeriod> installments = repaymentPeriods(generateSchedule(terms));
        assertEquals(13, installments.size());

        // Installments 1, 2, 3 must have principal = 0.00 (1 partial + 2 contracted grace)
        assertMoneyEquals("0.00", installments.get(0).principalDue());
        assertMoneyEquals("50.00", installments.get(0).interestDue());
        assertMoneyEquals("0.00", installments.get(1).principalDue());
        assertMoneyEquals("100.00", installments.get(1).interestDue());
        assertMoneyEquals("0.00", installments.get(2).principalDue());
        assertMoneyEquals("100.00", installments.get(2).interestDue());

        // Installments 4..13 (10 installments) amortize 100% of principal
        for (int i = 3; i < 13; i++) {
            assertTrue(installments.get(i).principalDue().compareTo(BigDecimal.ZERO) > 0,
                    "Installment " + (i + 1) + " must amortize principal");
        }
        assertMoneyEquals("10000.00", sumPrincipal(installments));

        // Persisted detail retains original N=12 and grace=2
        LoanProductRelatedDetail detail = terms.toLoanProductRelatedDetail();
        assertEquals(12, detail.getNumberOfRepayments());
        assertEquals(2, detail.getGraceOnPrincipalPayment());
        assertTrue(detail.isUseFixed30DayPartialPeriod());
    }

    @Test
    void shouldBeIdempotentWhenReconstructingTermsFromToLoanProductRelatedDetail() {
        LocalDate disbursementDate = LocalDate.of(2026, 1, 15);
        LocalDate firstRepaymentDate = LocalDate.of(2026, 1, 31);

        // Case A: no pre-existing principal grace
        LoanApplicationTerms originalNoGrace = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, firstRepaymentDate,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
        LoanProductRelatedDetail detailNoGrace = originalNoGrace.toLoanProductRelatedDetail();

        assertEquals(12, detailNoGrace.getNumberOfRepayments(), "Persisted N must remain 12, not 13");
        assertNull(detailNoGrace.getGraceOnPrincipalPayment(), "Persisted grace must remain null, not 1");
        assertTrue(detailNoGrace.isUseFixed30DayPartialPeriod());

        LoanApplicationTerms reconstructedNoGrace = reconstructFromDetail(detailNoGrace, disbursementDate, firstRepaymentDate);
        assertTrue(reconstructedNoGrace.isShortInitialPartialPeriodApplied());
        assertEquals(12, reconstructedNoGrace.getNumberOfRepayments(), "Contracted N must remain 12");
        assertEquals(13, reconstructedNoGrace.fetchNumberOfRepaymentsAfterExceptions(), "Reconstructed terms must yield 13, never 14");
        List<LoanScheduleModelPeriod> reconstructedPeriods = repaymentPeriods(generateSchedule(reconstructedNoGrace));
        assertEquals(13, reconstructedPeriods.size(), "Reconstructed schedule must have 13 installments, never 14");
        assertMoneyEquals("0.00", reconstructedPeriods.get(0).principalDue());
        assertMoneyEquals("50.00", reconstructedPeriods.get(0).interestDue());

        // Case B: pre-existing principal grace = 2
        LoanApplicationTerms originalWithGrace = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, firstRepaymentDate,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, 2);
        LoanProductRelatedDetail detailWithGrace = originalWithGrace.toLoanProductRelatedDetail();

        assertEquals(12, detailWithGrace.getNumberOfRepayments());
        assertEquals(2, detailWithGrace.getGraceOnPrincipalPayment());

        LoanApplicationTerms reconstructedWithGrace = reconstructFromDetail(detailWithGrace, disbursementDate, firstRepaymentDate);
        assertEquals(12, reconstructedWithGrace.getNumberOfRepayments());
        assertEquals(13, reconstructedWithGrace.fetchNumberOfRepaymentsAfterExceptions());
        List<LoanScheduleModelPeriod> reconstructedGracePeriods = repaymentPeriods(generateSchedule(reconstructedWithGrace));
        assertEquals(13, reconstructedGracePeriods.size());
        assertMoneyEquals("0.00", reconstructedGracePeriods.get(0).principalDue());
        assertMoneyEquals("0.00", reconstructedGracePeriods.get(1).principalDue());
        assertMoneyEquals("0.00", reconstructedGracePeriods.get(2).principalDue());
        assertTrue(reconstructedGracePeriods.get(3).principalDue().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void shouldNotAddExtraInstallmentOnFullMonthOrLongFirstPeriodBoundaries() {
        List<LocalDate[]> nonShortBoundaries = List.of(
                // 31 Jan -> 28 Feb (full month end-to-end, fraction = 1.0)
                new LocalDate[] { LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28) },
                // 31 Jan -> 29 Feb 2028 (leap year full month end-to-end, fraction = 1.0)
                new LocalDate[] { LocalDate.of(2028, 1, 31), LocalDate.of(2028, 2, 29) },
                // 28 Feb -> 31 Mar (full month end-to-end, fraction = 1.0)
                new LocalDate[] { LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31) },
                // 28 Feb -> 28 Mar 2025 (full month with seed=28, fraction = 1.0)
                new LocalDate[] { LocalDate.of(2025, 2, 28), LocalDate.of(2025, 3, 28) },
                // 01 Jan -> 01 Feb (full month = 1.0)
                new LocalDate[] { LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1) },
                // 25 Jan -> 28 Feb (long first period = 35/30)
                new LocalDate[] { LocalDate.of(2026, 1, 25), LocalDate.of(2026, 2, 28) });

        for (LocalDate[] pair : nonShortBoundaries) {
            LoanApplicationTerms terms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, pair[0], pair[1],
                    InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
            assertFalse(terms.isShortInitialPartialPeriodApplied(),
                    "Must not apply short initial period for " + pair[0] + " -> " + pair[1]);
            assertEquals(12, terms.getNumberOfRepayments(), "Must stay 12 installments for " + pair[0] + " -> " + pair[1]);

            List<LoanScheduleModelPeriod> installments = repaymentPeriods(generateSchedule(terms));
            assertEquals(12, installments.size(), "Schedule must have 12 installments for " + pair[0] + " -> " + pair[1]);
            assertTrue(installments.get(0).principalDue().compareTo(BigDecimal.ZERO) > 0,
                    "Installment 1 must amortize principal for " + pair[0] + " -> " + pair[1]);
        }
    }

    @Test
    void shouldCalculateExactFixed30DayFractionsForInterestRecalculationSubPeriods() {
        // Seed date = 2026-01-31 (month-end day 31 triggers CalendarUtils.adjustDate trap on day 29/30!)
        LocalDate disbursementDate = LocalDate.of(2026, 1, 15);
        LocalDate seedFirstRepaymentDate = LocalDate.of(2026, 1, 31);

        LoanApplicationTerms sameAsTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, seedFirstRepaymentDate,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
        LoanApplicationTerms dailyTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, seedFirstRepaymentDate,
                InterestCalculationPeriodMethod.DAILY, false, true, null);

        record SubPeriodCase(String label, LocalDate start, LocalDate end, int expectedDays, String expectedInterest) {
        }

        List<SubPeriodCase> cases = List.of(
                new SubPeriodCase("28 Feb -> 15 Mar", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 15), 15, "50.00"),
                new SubPeriodCase("15 Mar -> 31 Mar", LocalDate.of(2026, 3, 15), LocalDate.of(2026, 3, 31), 15, "50.00"),
                new SubPeriodCase("31 Jan -> 15 Feb", LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 15), 15, "50.00"),
                new SubPeriodCase("15 Feb -> 28 Feb", LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 28), 15, "50.00"),
                new SubPeriodCase("29 Mar -> 31 Mar (CalendarUtils.adjustDate trap, seed=31 Jan)", LocalDate.of(2026, 3, 29),
                        LocalDate.of(2026, 3, 31), 1, "3.33"));

        MathContext mc = MoneyHelper.getMathContext();
        for (SubPeriodCase c : cases) {
            BigDecimal expectedFraction = BigDecimal.valueOf(c.expectedDays()).divide(BigDecimal.valueOf(30), mc);

            BigDecimal sameAsFraction = sameAsTerms.calculatePeriodsBetweenDates(c.start(), c.end());
            BigDecimal dailyFraction = dailyTerms.calculatePeriodsBetweenDates(c.start(), c.end());

            assertEquals(0, expectedFraction.compareTo(sameAsFraction), c.label() + " [SAME_AS_REPAYMENT] fraction");
            assertEquals(0, expectedFraction.compareTo(dailyFraction), c.label() + " [DAILY] fraction");
            assertTrue(sameAsFraction.compareTo(BigDecimal.ZERO) > 0, c.label() + " fraction must be strictly positive");

            PrincipalInterest sameAsPI = sameAsTerms.calculateTotalInterestForPeriod(periodsInYearCalculator, BigDecimal.ZERO, 2, mc,
                    Money.zero(USD), Money.of(USD, PRINCIPAL_10000), c.start(), c.end());
            PrincipalInterest dailyPI = dailyTerms.calculateTotalInterestForPeriod(periodsInYearCalculator, BigDecimal.ZERO, 2, mc,
                    Money.zero(USD), Money.of(USD, PRINCIPAL_10000), c.start(), c.end());

            assertMoneyEquals(c.expectedInterest(), sameAsPI.interest().getAmount(), c.label() + " [SAME_AS_REPAYMENT] interest");
            assertMoneyEquals(c.expectedInterest(), dailyPI.interest().getAmount(), c.label() + " [DAILY] interest");
        }

        // Strict 30/360 conservation: splitting Feb OR Mar on the 15th sums to exact 1.0 (zero drift)
        BigDecimal febSplitSum = sameAsTerms.calculatePeriodsBetweenDates(LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 15))
                .add(sameAsTerms.calculatePeriodsBetweenDates(LocalDate.of(2026, 2, 15), LocalDate.of(2026, 2, 28)));
        BigDecimal marSplitSum = sameAsTerms.calculatePeriodsBetweenDates(LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 15))
                .add(sameAsTerms.calculatePeriodsBetweenDates(LocalDate.of(2026, 3, 15), LocalDate.of(2026, 3, 31)));
        assertEquals(0, BigDecimal.ONE.compareTo(febSplitSum), "Feb split (15/30 + 15/30) must equal exact 1.0");
        assertEquals(0, BigDecimal.ONE.compareTo(marSplitSum), "Mar split (15/30 + 15/30) must equal exact 1.0");
    }

    @Test
    void shouldCalculateExactPrepaymentAndTopUpInterestAcrossEndOfMonthBoundaries() {
        // Seed date = 2026-01-31 (month-end day 31): verifies off-by-1 boundary when startDate is 28 Feb / 30 Apr
        // and prepayment/top-up occurs on day 28, 29, 30, or 31 of the following 31-day month.
        LocalDate disbursementDate = LocalDate.of(2026, 1, 15);
        LocalDate seedFirstRepaymentDate = LocalDate.of(2026, 1, 31);

        LoanApplicationTerms sameAsTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, seedFirstRepaymentDate,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true, null);
        LoanApplicationTerms dailyTerms = buildTerms(PRINCIPAL_10000, RATE_12_ANNUAL, 12, disbursementDate, seedFirstRepaymentDate,
                InterestCalculationPeriodMethod.DAILY, false, true, null);

        MathContext mc = MoneyHelper.getMathContext();

        record BoundaryCase(String label, LocalDate start, LocalDate end, BigDecimal expectedFraction, String expectedInterest) {
        }

        List<BoundaryCase> cases = List.of(
                new BoundaryCase("31 Jan -> 15 Feb (15/30)", LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 15),
                        BigDecimal.valueOf(15).divide(BigDecimal.valueOf(30), mc), "50.00"),
                new BoundaryCase("31 Jan -> 28 Feb (full month = 1.0)", LocalDate.of(2026, 1, 31), LocalDate.of(2026, 2, 28),
                        BigDecimal.ONE, "100.00"),
                new BoundaryCase("28 Feb -> 15 Mar (15/30)", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 15),
                        BigDecimal.valueOf(15).divide(BigDecimal.valueOf(30), mc), "50.00"),
                new BoundaryCase("28 Feb -> 27 Mar (27/30)", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 27),
                        BigDecimal.valueOf(27).divide(BigDecimal.valueOf(30), mc), "90.00"),
                new BoundaryCase("28 Feb -> 28 Mar (28/30, off-by-1 boundary)", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 28),
                        BigDecimal.valueOf(28).divide(BigDecimal.valueOf(30), mc), "93.33"),
                new BoundaryCase("28 Feb -> 29 Mar (29/30, off-by-1 boundary)", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 29),
                        BigDecimal.valueOf(29).divide(BigDecimal.valueOf(30), mc), "96.67"),
                new BoundaryCase("28 Feb -> 30 Mar (30/30 = 1.0, off-by-1 boundary)", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 30),
                        BigDecimal.ONE, "100.00"),
                new BoundaryCase("28 Feb -> 31 Mar (full month = 1.0)", LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31),
                        BigDecimal.ONE, "100.00"),
                new BoundaryCase("30 Apr -> 30 May (30/30 = 1.0, off-by-1 boundary)", LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 30),
                        BigDecimal.ONE, "100.00"),
                new BoundaryCase("30 Apr -> 31 May (full month = 1.0)", LocalDate.of(2026, 4, 30), LocalDate.of(2026, 5, 31),
                        BigDecimal.ONE, "100.00"));

        for (BoundaryCase c : cases) {
            BigDecimal sameAsFraction = sameAsTerms.calculatePeriodsBetweenDates(c.start(), c.end());
            BigDecimal dailyFraction = dailyTerms.calculatePeriodsBetweenDates(c.start(), c.end());

            assertEquals(0, c.expectedFraction().compareTo(sameAsFraction),
                    c.label() + " [SAME_AS_REPAYMENT] fraction expected " + c.expectedFraction() + " but was " + sameAsFraction);
            assertEquals(0, c.expectedFraction().compareTo(dailyFraction),
                    c.label() + " [DAILY] fraction expected " + c.expectedFraction() + " but was " + dailyFraction);

            PrincipalInterest sameAsPI = sameAsTerms.calculateTotalInterestForPeriod(periodsInYearCalculator, BigDecimal.ZERO, 2, mc,
                    Money.zero(USD), Money.of(USD, PRINCIPAL_10000), c.start(), c.end());
            PrincipalInterest dailyPI = dailyTerms.calculateTotalInterestForPeriod(periodsInYearCalculator, BigDecimal.ZERO, 2, mc,
                    Money.zero(USD), Money.of(USD, PRINCIPAL_10000), c.start(), c.end());

            assertMoneyEquals(c.expectedInterest(), sameAsPI.interest().getAmount(), c.label() + " [SAME_AS_REPAYMENT] interest");
            assertMoneyEquals(c.expectedInterest(), dailyPI.interest().getAmount(), c.label() + " [DAILY] interest");
        }
    }

    // =========================================================================
    // Helper methods
    // =========================================================================

    private LoanApplicationTerms buildTerms(BigDecimal principal, BigDecimal annualRate, int numberOfRepayments, LocalDate disbursementDate,
            LocalDate firstRepaymentDate, InterestCalculationPeriodMethod calcMethod, boolean allowPartialPeriodInterestCalculation,
            boolean useFixed30DayPartialPeriod, Integer graceOnPrincipalPayment) {
        return LoanApplicationTerms.assembleFrom(USD_DATA, numberOfRepayments, PeriodFrequencyType.MONTHS, numberOfRepayments, 1,
                PeriodFrequencyType.MONTHS, null, null, AmortizationMethod.EQUAL_INSTALLMENTS, InterestMethod.DECLINING_BALANCE, annualRate,
                PeriodFrequencyType.YEARS, annualRate, calcMethod, allowPartialPeriodInterestCalculation, Money.of(USD, principal),
                disbursementDate, firstRepaymentDate, firstRepaymentDate, graceOnPrincipalPayment, null, null, null, disbursementDate,
                Money.zero(USD), false, null, Collections.emptyList(), null, null, DaysInMonthType.DAYS_30, DaysInYearType.DAYS_360, false,
                RecalculationFrequencyType.INVALID, null, InterestRecalculationCompoundingMethod.NONE, null,
                RecalculationFrequencyType.INVALID, BigDecimal.ZERO, null, LoanPreCloseInterestCalculationStrategy.TILL_PRE_CLOSURE_DATE,
                null, principal, Collections.emptyList(), true, null, false, holidayDetailDTO, false, false, false, null, false, false,
                null, false, RepaymentStartDateType.DISBURSEMENT_DATE, disbursementDate, LoanScheduleType.CUMULATIVE,
                LoanScheduleProcessingType.HORIZONTAL, null, false, Collections.emptyList(), LoanChargeOffBehaviour.REGULAR, false,
                DaysInYearCustomStrategyType.FULL_LEAP_YEAR, false, null, null, null, false, null, null, null, false, false,
                useFixed30DayPartialPeriod);
    }

    private LoanApplicationTerms reconstructFromDetail(LoanProductRelatedDetail detail, LocalDate disbursementDate,
            LocalDate firstRepaymentDate) {
        return LoanApplicationTerms.assembleFrom(USD_DATA, detail.getNumberOfRepayments(), detail.getRepaymentPeriodFrequencyType(), null,
                null, disbursementDate, firstRepaymentDate, firstRepaymentDate, Money.zero(USD), detail, false, null,
                Collections.emptyList(), null, disbursementDate, BigDecimal.ZERO, null, RecalculationFrequencyType.INVALID, null,
                InterestRecalculationCompoundingMethod.NONE, null, RecalculationFrequencyType.INVALID,
                LoanPreCloseInterestCalculationStrategy.TILL_PRE_CLOSURE_DATE, null, null, detail.getPrincipal().getAmount(),
                detail.getAnnualNominalInterestRate(), Collections.emptyList(), null, null, false, holidayDetailDTO, false, false, false,
                null, false, RepaymentStartDateType.DISBURSEMENT_DATE, disbursementDate, false);
    }

    private LoanScheduleModel generateSchedule(LoanApplicationTerms terms) {
        return scheduleGenerator.generate(MoneyHelper.getMathContext(), terms, new HashSet<>(), holidayDetailDTO);
    }

    private List<LoanScheduleModelPeriod> repaymentPeriods(LoanScheduleModel schedule) {
        return schedule.getPeriods().stream().filter(LoanScheduleModelPeriod::isRepaymentPeriod).toList();
    }

    private BigDecimal sumPrincipal(List<LoanScheduleModelPeriod> periods) {
        return periods.stream().map(LoanScheduleModelPeriod::principalDue).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal sumInterest(List<LoanScheduleModelPeriod> periods) {
        return periods.stream().map(LoanScheduleModelPeriod::interestDue).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void assertMoneyEquals(String expected, BigDecimal actual) {
        assertMoneyEquals(new BigDecimal(expected), actual, "Money mismatch");
    }

    private void assertMoneyEquals(String expected, BigDecimal actual, String message) {
        assertMoneyEquals(new BigDecimal(expected), actual, message);
    }

    private void assertMoneyEquals(BigDecimal expected, BigDecimal actual, String message) {
        assertEquals(0, expected.setScale(2, RoundingMode.HALF_EVEN).compareTo(actual.setScale(2, RoundingMode.HALF_EVEN)),
                message + " — expected: " + expected + " but was: " + actual);
    }
}
