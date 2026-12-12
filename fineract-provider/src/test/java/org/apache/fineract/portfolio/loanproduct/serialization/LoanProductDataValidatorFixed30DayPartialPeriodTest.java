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
package org.apache.fineract.portfolio.loanproduct.serialization;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import org.apache.fineract.accounting.common.AccountingRuleType;
import org.apache.fineract.accounting.producttoaccountmapping.service.ProductToGLAccountMappingHelper;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.organisation.monetary.domain.MonetaryCurrency;
import org.apache.fineract.organisation.monetary.domain.Money;
import org.apache.fineract.organisation.monetary.domain.MoneyHelper;
import org.apache.fineract.portfolio.common.domain.DaysInMonthType;
import org.apache.fineract.portfolio.common.domain.DaysInYearType;
import org.apache.fineract.portfolio.common.domain.PeriodFrequencyType;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleTransactionProcessorFactory;
import org.apache.fineract.portfolio.loanaccount.domain.transactionprocessor.LoanRepaymentScheduleTransactionProcessor;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleProcessingType;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleType;
import org.apache.fineract.portfolio.loanproduct.LoanProductConstants;
import org.apache.fineract.portfolio.loanproduct.domain.AdvancedPaymentAllocationsJsonParser;
import org.apache.fineract.portfolio.loanproduct.domain.AdvancedPaymentAllocationsValidator;
import org.apache.fineract.portfolio.loanproduct.domain.AmortizationMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestCalculationPeriodMethod;
import org.apache.fineract.portfolio.loanproduct.domain.InterestMethod;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProduct;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.apache.fineract.portfolio.loanproduct.domain.RepaymentStartDateType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoanProductDataValidatorFixed30DayPartialPeriodTest {

    private static final MonetaryCurrency USD = new MonetaryCurrency("USD", 2, null);

    private LoanProductDataValidator validator;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setTenant(new FineractPlatformTenant(1L, "default", "Default", "UTC", null));
        MoneyHelper.initializeTenantRoundingMode("default", 6);

        FromJsonHelper fromJsonHelper = new FromJsonHelper();
        LoanRepaymentScheduleTransactionProcessorFactory processorFactory = mock(LoanRepaymentScheduleTransactionProcessorFactory.class);
        lenient().when(processorFactory.determineProcessor("mifos-standard-strategy"))
                .thenReturn(mock(LoanRepaymentScheduleTransactionProcessor.class));

        validator = new LoanProductDataValidator(fromJsonHelper, processorFactory, mock(AdvancedPaymentAllocationsJsonParser.class),
                mock(AdvancedPaymentAllocationsValidator.class), mock(ProductToGLAccountMappingHelper.class));
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    // =========================================================================
    // Positive Validations (Create)
    // =========================================================================

    @Test
    void shouldAcceptCreateWhenFixed30DayEnabledWithSameAsRepaymentAndPartialPeriodAllowed() {
        String json = buildCreateJson(PeriodFrequencyType.MONTHS.getValue(), DaysInMonthType.DAYS_30.getValue(),
                DaysInYearType.DAYS_360.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), true, true);

        assertDoesNotThrow(() -> validator.validateForCreate(JsonCommand.from(json)));
    }

    @Test
    void shouldAcceptCreateWhenFixed30DayEnabledWithDailyAnd30By360() {
        String json = buildCreateJson(PeriodFrequencyType.MONTHS.getValue(), DaysInMonthType.DAYS_30.getValue(),
                DaysInYearType.DAYS_360.getValue(), InterestCalculationPeriodMethod.DAILY.getValue(), false, true);

        assertDoesNotThrow(() -> validator.validateForCreate(JsonCommand.from(json)));
    }

    @Test
    void shouldAcceptCreateWhenFixed30DayDisabledWithAnyConfiguration() {
        String json = buildCreateJson(PeriodFrequencyType.WEEKS.getValue(), DaysInMonthType.ACTUAL.getValue(),
                DaysInYearType.DAYS_365.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), false, false);

        assertDoesNotThrow(() -> validator.validateForCreate(JsonCommand.from(json)));
    }

    // =========================================================================
    // Negative Validations (Create)
    // =========================================================================

    @Test
    void shouldRejectCreateWhenDaysInMonthIsActual() {
        String json = buildCreateJson(PeriodFrequencyType.MONTHS.getValue(), DaysInMonthType.ACTUAL.getValue(),
                DaysInYearType.DAYS_360.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), true, true);

        assertValidationFailsForFixed30Day(() -> validator.validateForCreate(JsonCommand.from(json)), "requires.30.days.in.month");
    }

    @Test
    void shouldRejectCreateWhenDaysInYearIs365() {
        String json = buildCreateJson(PeriodFrequencyType.MONTHS.getValue(), DaysInMonthType.DAYS_30.getValue(),
                DaysInYearType.DAYS_365.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), true, true);

        assertValidationFailsForFixed30Day(() -> validator.validateForCreate(JsonCommand.from(json)), "requires.360.days.in.year");
    }

    @Test
    void shouldRejectCreateWhenDaysInYearIsActual() {
        String json = buildCreateJson(PeriodFrequencyType.MONTHS.getValue(), DaysInMonthType.DAYS_30.getValue(),
                DaysInYearType.ACTUAL.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), true, true);

        assertValidationFailsForFixed30Day(() -> validator.validateForCreate(JsonCommand.from(json)), "requires.360.days.in.year");
    }

    @Test
    void shouldRejectCreateWhenRepaymentFrequencyIsWeeks() {
        String json = buildCreateJson(PeriodFrequencyType.WEEKS.getValue(), DaysInMonthType.DAYS_30.getValue(),
                DaysInYearType.DAYS_360.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), true, true);

        assertValidationFailsForFixed30Day(() -> validator.validateForCreate(JsonCommand.from(json)),
                "requires.monthly.repayment.frequency");
    }

    @Test
    void shouldRejectCreateWhenRepaymentFrequencyIsDays() {
        String json = buildCreateJson(PeriodFrequencyType.DAYS.getValue(), DaysInMonthType.DAYS_30.getValue(),
                DaysInYearType.DAYS_360.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), true, true);

        assertValidationFailsForFixed30Day(() -> validator.validateForCreate(JsonCommand.from(json)),
                "requires.monthly.repayment.frequency");
    }

    @Test
    void shouldRejectCreateWhenSameAsRepaymentWithoutPartialPeriodInterestCalculation() {
        String json = buildCreateJson(PeriodFrequencyType.MONTHS.getValue(), DaysInMonthType.DAYS_30.getValue(),
                DaysInYearType.DAYS_360.getValue(), InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD.getValue(), false, true);

        assertValidationFailsForFixed30Day(() -> validator.validateForCreate(JsonCommand.from(json)),
                "requires.partial.period.interest.calculation");
    }

    // =========================================================================
    // Update Validations (Positive & Negative against existing LoanProduct)
    // =========================================================================

    @Test
    void shouldRejectUpdateWhenDisablingPartialPeriodWhileFixed30DayRemainsEnabled() {
        LoanProduct existing = mockExistingProduct(PeriodFrequencyType.MONTHS, DaysInMonthType.DAYS_30, DaysInYearType.DAYS_360,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);

        String updateJson = """
                {
                  "allowPartialPeriodInterestCalculation": false,
                  "locale": "en"
                }
                """;

        assertValidationFailsForFixed30Day(() -> validator.validateForUpdate(JsonCommand.from(updateJson), existing),
                "requires.partial.period.interest.calculation");
    }

    @Test
    void shouldRejectUpdateWhenChangingDaysInYearTo365WhileFixed30DayRemainsEnabled() {
        LoanProduct existing = mockExistingProduct(PeriodFrequencyType.MONTHS, DaysInMonthType.DAYS_30, DaysInYearType.DAYS_360,
                InterestCalculationPeriodMethod.DAILY, false, true);

        String updateJson = """
                {
                  "daysInYearType": 365,
                  "locale": "en"
                }
                """;

        assertValidationFailsForFixed30Day(() -> validator.validateForUpdate(JsonCommand.from(updateJson), existing),
                "requires.360.days.in.year");
    }

    @Test
    void shouldRejectUpdateWhenEnablingFixed30DayOnNon30By360ExistingProduct() {
        LoanProduct existing = mockExistingProduct(PeriodFrequencyType.MONTHS, DaysInMonthType.ACTUAL, DaysInYearType.DAYS_365,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, false);

        String updateJson = """
                {
                  "useFixed30DayPartialPeriod": true,
                  "locale": "en"
                }
                """;

        assertValidationFailsForFixed30Day(() -> validator.validateForUpdate(JsonCommand.from(updateJson), existing),
                "requires.30.days.in.month");
    }

    @Test
    void shouldAcceptUpdateWhenEnablingFixed30DayOnCompatibleExistingProduct() {
        LoanProduct existing = mockExistingProduct(PeriodFrequencyType.MONTHS, DaysInMonthType.DAYS_30, DaysInYearType.DAYS_360,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, false);

        String updateJson = """
                {
                  "useFixed30DayPartialPeriod": true,
                  "locale": "en"
                }
                """;

        assertDoesNotThrow(() -> validator.validateForUpdate(JsonCommand.from(updateJson), existing));
    }

    @Test
    void shouldAcceptUpdateWhenDisablingFixed30DayAndSwitchingToActual365() {
        LoanProduct existing = mockExistingProduct(PeriodFrequencyType.MONTHS, DaysInMonthType.DAYS_30, DaysInYearType.DAYS_360,
                InterestCalculationPeriodMethod.SAME_AS_REPAYMENT_PERIOD, true, true);

        String updateJson = """
                {
                  "useFixed30DayPartialPeriod": false,
                  "daysInMonthType": 1,
                  "daysInYearType": 365,
                  "locale": "en"
                }
                """;

        assertDoesNotThrow(() -> validator.validateForUpdate(JsonCommand.from(updateJson), existing));
    }

    // =========================================================================
    // Helper methods
    // =========================================================================

    private LoanProduct mockExistingProduct(PeriodFrequencyType repaymentFreq, DaysInMonthType daysInMonth, DaysInYearType daysInYear,
            InterestCalculationPeriodMethod calcMethod, boolean allowPartial, boolean useFixed30Day) {
        LoanProduct product = mock(LoanProduct.class);
        LoanProductRelatedDetail detail = mock(LoanProductRelatedDetail.class);
        Money principal = Money.of(USD, new BigDecimal("10000.00"));
        when(product.getLoanProductRelatedDetail()).thenReturn(detail);
        lenient().when(product.getPrincipalAmount()).thenReturn(principal);
        lenient().when(product.getMinPrincipalAmount()).thenReturn(Money.of(USD, new BigDecimal("100.00")));
        lenient().when(product.getMaxPrincipalAmount()).thenReturn(Money.of(USD, new BigDecimal("100000.00")));
        lenient().when(product.getCurrency()).thenReturn(USD);
        lenient().when(product.getNominalInterestRatePerPeriod()).thenReturn(new BigDecimal("12.00"));
        lenient().when(product.getMinNominalInterestRatePerPeriod()).thenReturn(new BigDecimal("1.00"));
        lenient().when(product.getMaxNominalInterestRatePerPeriod()).thenReturn(new BigDecimal("30.00"));
        lenient().when(product.getNumberOfRepayments()).thenReturn(12);
        lenient().when(product.getMinNumberOfRepayments()).thenReturn(1);
        lenient().when(product.getMaxNumberOfRepayments()).thenReturn(60);
        lenient().when(product.getAccountingRule()).thenReturn(AccountingRuleType.NONE);
        lenient().when(product.getRepaymentStartDateType()).thenReturn(RepaymentStartDateType.DISBURSEMENT_DATE);
        lenient().when(product.getTransactionProcessingStrategyCode()).thenReturn("mifos-standard-strategy");
        lenient().when(product.isLinkedToFloatingInterestRate()).thenReturn(false);
        lenient().when(product.isAllowApprovedDisbursedAmountsOverApplied()).thenReturn(false);
        lenient().when(detail.getPrincipal()).thenReturn(principal);
        lenient().when(detail.getNominalInterestRatePerPeriod()).thenReturn(new BigDecimal("12.00"));
        lenient().when(detail.getRepaymentPeriodFrequencyType()).thenReturn(repaymentFreq);
        lenient().when(detail.getInterestPeriodFrequencyType()).thenReturn(PeriodFrequencyType.YEARS);
        lenient().when(detail.getAmortizationMethod()).thenReturn(AmortizationMethod.EQUAL_INSTALLMENTS);
        lenient().when(detail.getInterestMethod()).thenReturn(InterestMethod.DECLINING_BALANCE);
        lenient().when(detail.getLoanScheduleType()).thenReturn(LoanScheduleType.CUMULATIVE);
        lenient().when(detail.getLoanScheduleProcessingType()).thenReturn(LoanScheduleProcessingType.HORIZONTAL);
        lenient().when(detail.getDaysInMonthType()).thenReturn(daysInMonth.getValue());
        lenient().when(detail.getDaysInYearType()).thenReturn(daysInYear.getValue());
        lenient().when(detail.getInterestCalculationPeriodMethod()).thenReturn(calcMethod);
        lenient().when(detail.isAllowPartialPeriodInterestCalculation()).thenReturn(allowPartial);
        lenient().when(detail.isUseFixed30DayPartialPeriod()).thenReturn(useFixed30Day);
        lenient().when(detail.isInterestRecalculationEnabled()).thenReturn(false);
        lenient().when(detail.isEqualAmortization()).thenReturn(false);
        lenient().when(detail.getGraceOnPrincipalPayment()).thenReturn(0);
        lenient().when(detail.getGraceOnInterestPayment()).thenReturn(0);
        lenient().when(detail.getGraceOnInterestCharged()).thenReturn(0);
        lenient().when(detail.getNumberOfRepayments()).thenReturn(12);
        return product;
    }

    private void assertValidationFailsForFixed30Day(Runnable action, String expectedCodeSuffix) {
        PlatformApiDataValidationException ex = assertThrows(PlatformApiDataValidationException.class, action::run);
        boolean matched = ex.getErrors().stream()
                .anyMatch(err -> LoanProductConstants.USE_FIXED_30_DAY_PARTIAL_PERIOD_PARAM_NAME.equals(err.getParameterName())
                        && err.getUserMessageGlobalisationCode() != null
                        && err.getUserMessageGlobalisationCode().endsWith(expectedCodeSuffix));
        assertTrue(matched, "Expected validation error on " + LoanProductConstants.USE_FIXED_30_DAY_PARTIAL_PERIOD_PARAM_NAME
                + " ending with '" + expectedCodeSuffix + "', but got: " + ex.getErrors());
    }

    private String buildCreateJson(int repaymentFrequencyType, int daysInMonthType, int daysInYearType, int interestCalculationPeriodType,
            boolean allowPartialPeriodInterestCalculation, boolean useFixed30DayPartialPeriod) {
        return """
                {
                  "name": "30-360 Test Product",
                  "shortName": "T360",
                  "currencyCode": "USD",
                  "digitsAfterDecimal": 2,
                  "inMultiplesOf": 1,
                  "principal": 10000,
                  "numberOfRepayments": 12,
                  "repaymentEvery": 1,
                  "repaymentFrequencyType": %d,
                  "amortizationType": 1,
                  "interestType": 0,
                  "interestCalculationPeriodType": %d,
                  "allowPartialPeriodInterestCalculation": %s,
                  "useFixed30DayPartialPeriod": %s,
                  "transactionProcessingStrategyCode": "mifos-standard-strategy",
                  "graceOnPrincipalPayment": 0,
                  "graceOnInterestPayment": 0,
                  "graceOnInterestCharged": 0,
                  "graceOnArrearsAgeing": 0,
                  "overdueDaysForNPA": 0,
                  "daysInYearType": %d,
                  "daysInMonthType": %d,
                  "isInterestRecalculationEnabled": false,
                  "interestRatePerPeriod": 12,
                  "interestRateFrequencyType": 3,
                  "accountingRule": 1,
                  "locale": "en"
                }
                """.formatted(repaymentFrequencyType, interestCalculationPeriodType, allowPartialPeriodInterestCalculation,
                useFixed30DayPartialPeriod, daysInYearType, daysInMonthType);
    }
}
