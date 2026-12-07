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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransaction;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionToRepaymentScheduleMapping;
import org.apache.fineract.portfolio.loanaccount.rediscount.domain.LoanRediscountRateHistory;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountInterestSplitCalculator;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountInterestSplitCalculator.InterestSplit;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoanRediscountInterestSplitCalculatorTest {

    private LoanRediscountInterestSplitCalculator calculator;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        MoneyHelper.initializeTenantRoundingMode("default", 6);
        calculator = new LoanRediscountInterestSplitCalculator();
    }

    @Test
    void shouldSplitExactProportionAndConserveCentsOnPeriodicAmounts() {
        Loan loan = mockRediscountedLoan("7.000000", "9.500000");
        List<LoanRediscountRateHistory> history = List.of(LoanRediscountRateHistory.createNew(1L, LocalDate.of(2026, 1, 1),
                new BigDecimal("7.000000"), new BigDecimal("9.500000"), false, 1L, OffsetDateTime.now(ZoneOffset.UTC)));

        for (String amountStr : List.of("95.00", "1000.01", "333.33", "0.01", "17.89")) {
            BigDecimal totalInterest = new BigDecimal(amountStr);
            LoanTransaction txn = mockTransaction(LocalDate.of(2026, 2, 1), totalInterest, Set.of());

            InterestSplit split = calculator.computeSplit(loan, txn, history);
            assertNotNull(split);
            assertEquals(0, totalInterest.compareTo(split.fundedInterest().add(split.intermediationInterest())),
                    "Cent conservation failed for " + amountStr);
        }

        LoanTransaction exactTxn = mockTransaction(LocalDate.of(2026, 2, 1), new BigDecimal("95.00"), Set.of());
        InterestSplit exactSplit = calculator.computeSplit(loan, exactTxn, history);
        assertEquals(0, new BigDecimal("70.00").compareTo(exactSplit.fundedInterest()));
        assertEquals(0, new BigDecimal("25.00").compareTo(exactSplit.intermediationInterest()));
    }

    @Test
    void shouldSplitPartialInterestPaymentProportionally() {
        Loan loan = mockRediscountedLoan("7.000000", "9.500000");
        LoanRepaymentScheduleInstallment installment = mockInstallment(LocalDate.of(2026, 1, 1));
        LoanTransactionToRepaymentScheduleMapping mapping = mockMapping(installment, new BigDecimal("47.50"));
        LoanTransaction txn = mockTransaction(LocalDate.of(2026, 2, 1), new BigDecimal("47.50"), Set.of(mapping));

        InterestSplit split = calculator.computeSplit(loan, txn, List.of());
        assertNotNull(split);
        assertEquals(0, new BigDecimal("35.00").compareTo(split.fundedInterest()));
        assertEquals(0, new BigDecimal("12.50").compareTo(split.intermediationInterest()));
        assertEquals(0, new BigDecimal("47.50").compareTo(split.fundedInterest().add(split.intermediationInterest())));
    }

    @Test
    void shouldHandleZeroMarginBoundaryWithoutIntermediationIncome() {
        Loan loan = mockRediscountedLoan("7.000000", "7.000000");
        LoanTransaction txn = mockTransaction(LocalDate.of(2026, 2, 1), new BigDecimal("123.45"), Set.of());

        InterestSplit split = calculator.computeSplit(loan, txn, List.of());
        assertNotNull(split);
        assertEquals(0, new BigDecimal("123.45").compareTo(split.fundedInterest()));
        assertEquals(0, new BigDecimal("0.00").compareTo(split.intermediationInterest()));
    }

    @Test
    void shouldRespectHistoricalRateTrancheForLateInstallmentPaidAfterRateChange() {
        Loan loan = mockRediscountedLoan("7.500000", "9.500000");

        LoanRediscountRateHistory initialTranche = LoanRediscountRateHistory.createNew(1L, LocalDate.of(2026, 1, 1),
                new BigDecimal("7.000000"), new BigDecimal("9.500000"), false, 1L, OffsetDateTime.now(ZoneOffset.UTC));
        LoanRediscountRateHistory changedTranche = LoanRediscountRateHistory.createNew(1L, LocalDate.of(2026, 7, 1),
                new BigDecimal("7.500000"), new BigDecimal("9.500000"), false, 1L, OffsetDateTime.now(ZoneOffset.UTC));

        LoanRepaymentScheduleInstallment installment6 = mockInstallment(LocalDate.of(2026, 6, 1));
        LoanRepaymentScheduleInstallment installment7 = mockInstallment(LocalDate.of(2026, 7, 1));

        Set<LoanTransactionToRepaymentScheduleMapping> mappings = new LinkedHashSet<>();
        mappings.add(mockMapping(installment6, new BigDecimal("95.00")));
        mappings.add(mockMapping(installment7, new BigDecimal("95.00")));

        LoanTransaction lateAndCurrentPayment = mockTransaction(LocalDate.of(2026, 8, 5), new BigDecimal("190.00"), mappings);

        InterestSplit split = calculator.computeSplit(loan, lateAndCurrentPayment, List.of(initialTranche, changedTranche));
        assertNotNull(split);
        // Installment 6 (7.0/9.5 * 95 = 70.00) + Installment 7 (7.5/9.5 * 95 = 75.00) = 145.00 funded, 45.00
        // intermediation
        assertEquals(0, new BigDecimal("145.00").compareTo(split.fundedInterest()));
        assertEquals(0, new BigDecimal("45.00").compareTo(split.intermediationInterest()));
        assertEquals(0, new BigDecimal("190.00").compareTo(split.fundedInterest().add(split.intermediationInterest())));
    }

    private Loan mockRediscountedLoan(String fundingRate, String clientRate) {
        Loan loan = mock(Loan.class);
        when(loan.isRediscounted()).thenReturn(true);
        when(loan.getCurrency()).thenReturn(new MonetaryCurrency("USD", 2, 0));
        when(loan.getRediscountFundingRate()).thenReturn(new BigDecimal(fundingRate));
        LoanProductRelatedDetail detail = mock(LoanProductRelatedDetail.class);
        when(detail.getAnnualNominalInterestRate()).thenReturn(new BigDecimal(clientRate));
        when(loan.getLoanRepaymentScheduleDetail()).thenReturn(detail);
        return loan;
    }

    private LoanRepaymentScheduleInstallment mockInstallment(LocalDate fromDate) {
        LoanRepaymentScheduleInstallment installment = mock(LoanRepaymentScheduleInstallment.class);
        when(installment.getFromDate()).thenReturn(fromDate);
        return installment;
    }

    private LoanTransactionToRepaymentScheduleMapping mockMapping(LoanRepaymentScheduleInstallment installment,
            BigDecimal interestPortion) {
        LoanTransactionToRepaymentScheduleMapping mapping = mock(LoanTransactionToRepaymentScheduleMapping.class);
        when(mapping.getLoanRepaymentScheduleInstallment()).thenReturn(installment);
        when(mapping.getInterestPortion()).thenReturn(interestPortion);
        return mapping;
    }

    private LoanTransaction mockTransaction(LocalDate date, BigDecimal interestPortion,
            Set<LoanTransactionToRepaymentScheduleMapping> mappings) {
        LoanTransaction txn = mock(LoanTransaction.class);
        when(txn.getTransactionDate()).thenReturn(date);
        when(txn.getInterestPortion()).thenReturn(interestPortion);
        when(txn.getLoanTransactionToRepaymentScheduleMappings()).thenReturn(mappings);
        return txn;
    }
}
