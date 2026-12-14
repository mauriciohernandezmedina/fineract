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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.apache.fineract.infrastructure.codes.domain.CodeValueRepository;
import org.apache.fineract.infrastructure.configuration.domain.ConfigurationDomainService;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.dataqueries.service.EntityDatatableChecksWritePlatformService;
import org.apache.fineract.organisation.monetary.domain.ApplicationCurrencyRepository;
import org.apache.fineract.portfolio.calendar.domain.CalendarInstanceRepository;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepository;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.prepayment.service.LoanExtraordinaryPrepaymentService;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanApplicationValidator;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanDisbursementValidator;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanDownPaymentTransactionValidator;
import org.apache.fineract.portfolio.loanaccount.serialization.LoanTransactionValidatorImpl;
import org.apache.fineract.portfolio.loanaccount.service.LoanUtilService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Real JSON-boundary validation tests for {@link LoanTransactionValidatorImpl#validateNewRepaymentTransaction(String)}
 * using a real {@link FromJsonHelper} and {@link org.apache.fineract.infrastructure.core.data.DataValidatorBuilder}.
 */
class LoanTransactionValidatorExtraordinaryPrepaymentTest {

    private LoanTransactionValidatorImpl validator;

    @BeforeEach
    void setUp() {
        validator = new LoanTransactionValidatorImpl(new FromJsonHelper(), mock(LoanApplicationValidator.class), mock(LoanRepository.class),
                mock(LoanRepositoryWrapper.class), mock(ApplicationCurrencyRepository.class), mock(LoanUtilService.class),
                mock(EntityDatatableChecksWritePlatformService.class), mock(CalendarInstanceRepository.class),
                mock(LoanDownPaymentTransactionValidator.class), mock(LoanDisbursementValidator.class), mock(CodeValueRepository.class),
                mock(ConfigurationDomainService.class), mock(LoanExtraordinaryPrepaymentService.class));
    }

    @Test
    void shouldAcceptRealSpanishPayloadForExtraordinaryPrincipalReduceTerm() {
        final String json = """
                {
                  "transactionDate": "31 enero 2026",
                  "externalId": null,
                  "paymentTypeId": null,
                  "note": "",
                  "transactionAmount": 10000,
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "es_HN",
                  "excessPaymentMode": "EXTRAORDINARY_PRINCIPAL",
                  "prepaymentStrategy": "REDUCE_TERM"
                }
                """;

        assertThatCode(() -> validator.validateNewRepaymentTransaction(json)).doesNotThrowAnyException();
    }

    @Test
    void shouldAcceptRealEnglishPayloadForExtraordinaryPrincipalReduceInstallment() {
        final String json = """
                {
                  "transactionDate": "31 January 2026",
                  "transactionAmount": 15000.50,
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "en",
                  "excessPaymentMode": "EXTRAORDINARY_PRINCIPAL",
                  "prepaymentStrategy": "REDUCE_INSTALLMENT"
                }
                """;

        assertThatCode(() -> validator.validateNewRepaymentTransaction(json)).doesNotThrowAnyException();
    }

    @Test
    void shouldAcceptNativeAdvanceInstallmentsAndOmittedExcessModePayloads() {
        final String explicitAdvanceJson = """
                {
                  "transactionDate": "31 enero 2026",
                  "transactionAmount": 10000,
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "es_HN",
                  "excessPaymentMode": "ADVANCE_INSTALLMENTS"
                }
                """;
        final String nativeOmittedJson = """
                {
                  "transactionDate": "31 enero 2026",
                  "transactionAmount": 10000,
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "es_HN"
                }
                """;

        assertThatCode(() -> validator.validateNewRepaymentTransaction(explicitAdvanceJson)).doesNotThrowAnyException();
        assertThatCode(() -> validator.validateNewRepaymentTransaction(nativeOmittedJson)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectExtraordinaryPrincipalWhenPrepaymentStrategyIsMissing() {
        final String json = """
                {
                  "transactionDate": "31 enero 2026",
                  "transactionAmount": 10000,
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "es_HN",
                  "excessPaymentMode": "EXTRAORDINARY_PRINCIPAL"
                }
                """;

        assertThatThrownBy(() -> validator.validateNewRepaymentTransaction(json)).isInstanceOf(PlatformApiDataValidationException.class)
                .satisfies(ex -> {
                    final PlatformApiDataValidationException validationEx = (PlatformApiDataValidationException) ex;
                    assertThat(validationEx.getErrors())
                            .anySatisfy(err -> assertThat(err.getParameterName()).isEqualTo("prepaymentStrategy"));
                });
    }

    @Test
    void shouldRejectInvalidExcessPaymentModeAndInvalidPrepaymentStrategy() {
        final String json = """
                {
                  "transactionDate": "31 enero 2026",
                  "transactionAmount": 10000,
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "es_HN",
                  "excessPaymentMode": "UNKNOWN_MODE",
                  "prepaymentStrategy": "UNKNOWN_STRATEGY"
                }
                """;

        assertThatThrownBy(() -> validator.validateNewRepaymentTransaction(json)).isInstanceOf(PlatformApiDataValidationException.class)
                .satisfies(ex -> {
                    final PlatformApiDataValidationException validationEx = (PlatformApiDataValidationException) ex;
                    assertThat(validationEx.getErrors()).extracting("parameterName").contains("excessPaymentMode", "prepaymentStrategy");
                });
    }
}
