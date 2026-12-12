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
package org.apache.fineract.portfolio.loanaccount.rescheduleloan.data;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.JsonElement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepaymentScheduleInstallment;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRescheduleRequestToTermVariationMapping;
import org.apache.fineract.portfolio.loanaccount.domain.LoanStatus;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariationType;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTermVariations;
import org.apache.fineract.portfolio.loanaccount.loanschedule.domain.LoanScheduleType;
import org.apache.fineract.portfolio.loanaccount.rescheduleloan.RescheduleLoansApiConstants;
import org.apache.fineract.portfolio.loanaccount.rescheduleloan.domain.LoanRescheduleRequest;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProductRelatedDetail;
import org.junit.jupiter.api.Test;

class LoanRescheduleRequestDataValidatorImplTest {

    @Test
    void validateEMIAndEndDateShouldFailWhenEndDateBeforeRescheduleFromDate() {
        FromJsonHelper fromJsonHelper = mock(FromJsonHelper.class);
        JsonElement jsonElement = mock(JsonElement.class);
        LocalDate rescheduleFromDate = LocalDate.of(2026, 3, 10);
        LocalDate endDate = LocalDate.of(2026, 3, 9);

        when(fromJsonHelper.extractLocalDateNamed(RescheduleLoansApiConstants.endDateParamName, jsonElement)).thenReturn(endDate);
        when(fromJsonHelper.extractBigDecimalWithLocaleNamed(RescheduleLoansApiConstants.emiParamName, jsonElement))
                .thenReturn(BigDecimal.valueOf(100));

        List<ApiParameterError> errors = new ArrayList<>();
        DataValidatorBuilder dataValidatorBuilder = new DataValidatorBuilder(errors).resource("loanreschedule");

        LoanRescheduleRequestDataValidatorImpl.validateEMIAndEndDate(fromJsonHelper, jsonElement, rescheduleFromDate, dataValidatorBuilder);

        assertEquals(1, errors.size());
        assertEquals(RescheduleLoansApiConstants.endDateParamName, errors.getFirst().getParameterName());
        assertTrue(errors.getFirst().getUserMessageGlobalisationCode().contains("end.date.before.reschedule.from.date"));
    }

    @Test
    void validateEMIAndEndDateShouldAllowNonInstallmentEndDate() {
        FromJsonHelper fromJsonHelper = mock(FromJsonHelper.class);
        JsonElement jsonElement = mock(JsonElement.class);
        LocalDate rescheduleFromDate = LocalDate.of(2026, 3, 10);
        LocalDate endDate = LocalDate.of(2026, 4, 13);

        when(fromJsonHelper.extractLocalDateNamed(RescheduleLoansApiConstants.endDateParamName, jsonElement)).thenReturn(endDate);
        when(fromJsonHelper.extractBigDecimalWithLocaleNamed(RescheduleLoansApiConstants.emiParamName, jsonElement))
                .thenReturn(BigDecimal.valueOf(100));

        List<ApiParameterError> errors = new ArrayList<>();
        DataValidatorBuilder dataValidatorBuilder = new DataValidatorBuilder(errors).resource("loanreschedule");

        LoanRescheduleRequestDataValidatorImpl.validateEMIAndEndDate(fromJsonHelper, jsonElement, rescheduleFromDate, dataValidatorBuilder);

        assertTrue(errors.isEmpty());
    }

    @Test
    void validateForCreateActionShouldAllowNewInterestRateForStandardLoan() {
        FromJsonHelper fromJsonHelper = new FromJsonHelper();
        LoanRescheduleRequestDataValidator progressiveDelegate = mock(LoanRescheduleRequestDataValidator.class);
        LoanRescheduleRequestDataValidatorImpl validator = new LoanRescheduleRequestDataValidatorImpl(fromJsonHelper, progressiveDelegate);

        LocalDate rescheduleFromDate = LocalDate.of(2026, 4, 1);
        Loan loan = buildMockLoan(false, rescheduleFromDate);
        JsonCommand command = buildCreateCommand(fromJsonHelper, """
                {
                  "loanId": 1,
                  "submittedOnDate": "2026-03-15",
                  "rescheduleFromDate": "2026-04-01",
                  "rescheduleReasonId": 1,
                  "newInterestRate": 12.0,
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en"
                }
                """);

        assertDoesNotThrow(() -> validator.validateForCreateAction(command, loan));
    }

    @Test
    void validateForCreateActionShouldRejectNewInterestRateForRediscountedLoan() {
        FromJsonHelper fromJsonHelper = new FromJsonHelper();
        LoanRescheduleRequestDataValidator progressiveDelegate = mock(LoanRescheduleRequestDataValidator.class);
        LoanRescheduleRequestDataValidatorImpl validator = new LoanRescheduleRequestDataValidatorImpl(fromJsonHelper, progressiveDelegate);

        LocalDate rescheduleFromDate = LocalDate.of(2026, 4, 1);
        Loan loan = buildMockLoan(true, rescheduleFromDate);
        JsonCommand command = buildCreateCommand(fromJsonHelper, """
                {
                  "loanId": 1,
                  "submittedOnDate": "2026-03-15",
                  "rescheduleFromDate": "2026-04-01",
                  "rescheduleReasonId": 1,
                  "newInterestRate": 12.0,
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en"
                }
                """);

        PlatformApiDataValidationException ex = assertThrows(PlatformApiDataValidationException.class,
                () -> validator.validateForCreateAction(command, loan));

        assertTrue(ex.getErrors().stream()
                .anyMatch(e -> RescheduleLoansApiConstants.newInterestRateParamName.equals(e.getParameterName())
                        && "validation.msg.rescheduleloan.newInterestRate.not.supported.for.rediscounted.loan"
                                .equals(e.getUserMessageGlobalisationCode())));
    }

    @Test
    void validateForCreateActionShouldAllowNonRateRescheduleForRediscountedLoan() {
        FromJsonHelper fromJsonHelper = new FromJsonHelper();
        LoanRescheduleRequestDataValidator progressiveDelegate = mock(LoanRescheduleRequestDataValidator.class);
        LoanRescheduleRequestDataValidatorImpl validator = new LoanRescheduleRequestDataValidatorImpl(fromJsonHelper, progressiveDelegate);

        LocalDate rescheduleFromDate = LocalDate.of(2026, 4, 1);
        Loan loan = buildMockLoan(true, rescheduleFromDate);
        JsonCommand command = buildCreateCommand(fromJsonHelper, """
                {
                  "loanId": 1,
                  "submittedOnDate": "2026-03-15",
                  "rescheduleFromDate": "2026-04-01",
                  "rescheduleReasonId": 1,
                  "extraTerms": 3,
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en"
                }
                """);

        assertDoesNotThrow(() -> validator.validateForCreateAction(command, loan));
    }

    @Test
    void validateForApproveActionShouldRejectInterestRateVariationForRediscountedLoan() {
        FromJsonHelper fromJsonHelper = new FromJsonHelper();
        LoanRescheduleRequestDataValidator progressiveDelegate = mock(LoanRescheduleRequestDataValidator.class);
        LoanRescheduleRequestDataValidatorImpl validator = new LoanRescheduleRequestDataValidatorImpl(fromJsonHelper, progressiveDelegate);

        LocalDate rescheduleFromDate = LocalDate.of(2026, 4, 1);
        Loan loan = buildMockLoan(true, rescheduleFromDate);
        LoanRescheduleRequest request = buildMockApproveRequest(loan, rescheduleFromDate, true);
        JsonCommand command = buildApproveCommand(fromJsonHelper);

        PlatformApiDataValidationException ex = assertThrows(PlatformApiDataValidationException.class,
                () -> validator.validateForApproveAction(command, request));

        assertTrue(ex.getErrors().stream()
                .anyMatch(e -> RescheduleLoansApiConstants.newInterestRateParamName.equals(e.getParameterName())
                        && "validation.msg.rescheduleloan.newInterestRate.not.supported.for.rediscounted.loan"
                                .equals(e.getUserMessageGlobalisationCode())));
    }

    @Test
    void validateForApproveActionShouldAllowInterestRateVariationForStandardLoan() {
        FromJsonHelper fromJsonHelper = new FromJsonHelper();
        LoanRescheduleRequestDataValidator progressiveDelegate = mock(LoanRescheduleRequestDataValidator.class);
        LoanRescheduleRequestDataValidatorImpl validator = new LoanRescheduleRequestDataValidatorImpl(fromJsonHelper, progressiveDelegate);

        LocalDate rescheduleFromDate = LocalDate.of(2026, 4, 1);
        Loan loan = buildMockLoan(false, rescheduleFromDate);
        LoanRescheduleRequest request = buildMockApproveRequest(loan, rescheduleFromDate, true);
        JsonCommand command = buildApproveCommand(fromJsonHelper);

        assertDoesNotThrow(() -> validator.validateForApproveAction(command, request));
    }

    private Loan buildMockLoan(final boolean rediscounted, final LocalDate rescheduleFromDate) {
        Loan loan = mock(Loan.class);
        LoanProductRelatedDetail detail = mock(LoanProductRelatedDetail.class);
        when(detail.getLoanScheduleType()).thenReturn(LoanScheduleType.CUMULATIVE);
        when(detail.getAnnualNominalInterestRate()).thenReturn(new BigDecimal("9.50"));

        LoanRepaymentScheduleInstallment installment = mock(LoanRepaymentScheduleInstallment.class);
        when(installment.isObligationsMet()).thenReturn(false);
        when(installment.getFromDate()).thenReturn(rescheduleFromDate.minusMonths(1));

        when(loan.getLoanProductRelatedDetail()).thenReturn(detail);
        when(loan.getLoanRepaymentScheduleDetail()).thenReturn(detail);
        when(loan.isChargedOff()).thenReturn(false);
        when(loan.getStatus()).thenReturn(LoanStatus.ACTIVE);
        when(loan.getDisbursementDate()).thenReturn(LocalDate.of(2026, 1, 1));
        when(loan.isMultiDisburmentLoan()).thenReturn(false);
        when(loan.isRediscounted()).thenReturn(rediscounted);
        when(loan.fetchLoanRepaymentScheduleInstallmentByDueDate(rescheduleFromDate)).thenReturn(installment);
        when(loan.getLoanCharges()).thenReturn(Collections.emptySet());
        return loan;
    }

    private LoanRescheduleRequest buildMockApproveRequest(final Loan loan, final LocalDate rescheduleFromDate,
            final boolean withInterestRateVariation) {
        LoanRescheduleRequest request = mock(LoanRescheduleRequest.class);
        when(request.getLoan()).thenReturn(loan);
        when(request.getSubmittedOnDate()).thenReturn(LocalDate.of(2026, 3, 15));
        when(request.getStatusEnum()).thenReturn(LoanStatus.SUBMITTED_AND_PENDING_APPROVAL.getValue());
        when(request.getRescheduleFromDate()).thenReturn(rescheduleFromDate);

        if (withInterestRateVariation) {
            LoanTermVariations variation = mock(LoanTermVariations.class);
            when(variation.getTermType()).thenReturn(LoanTermVariationType.INTEREST_RATE_FROM_INSTALLMENT);
            LoanRescheduleRequestToTermVariationMapping mapping = mock(LoanRescheduleRequestToTermVariationMapping.class);
            when(mapping.getLoanTermVariations()).thenReturn(variation);
            when(request.getLoanRescheduleRequestToTermVariationMappings()).thenReturn(Set.of(mapping));
        } else {
            when(request.getLoanRescheduleRequestToTermVariationMappings()).thenReturn(Collections.emptySet());
        }
        return request;
    }

    private JsonCommand buildCreateCommand(final FromJsonHelper fromJsonHelper, final String json) {
        JsonElement parsed = fromJsonHelper.parse(json);
        return JsonCommand.from(json, parsed, fromJsonHelper, RescheduleLoansApiConstants.ENTITY_NAME, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    private JsonCommand buildApproveCommand(final FromJsonHelper fromJsonHelper) {
        String json = """
                {
                  "approvedOnDate": "2026-03-20",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en"
                }
                """;
        JsonElement parsed = fromJsonHelper.parse(json);
        return JsonCommand.from(json, parsed, fromJsonHelper, RescheduleLoansApiConstants.ENTITY_NAME, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }
}
