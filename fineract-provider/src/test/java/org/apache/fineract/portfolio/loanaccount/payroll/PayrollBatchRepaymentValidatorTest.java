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
package org.apache.fineract.portfolio.loanaccount.payroll;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.exception.UnsupportedParameterException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.portfolio.loanaccount.payroll.validator.PayrollBatchRepaymentValidator;
import org.apache.fineract.portfolio.loanaccount.payroll.validator.PayrollBatchRepaymentValidator.ValidatedPayrollBatchRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PayrollBatchRepaymentValidatorTest {

    private PayrollBatchRepaymentValidator validator;

    @BeforeEach
    void setUp() {
        validator = new PayrollBatchRepaymentValidator(new FromJsonHelper());
    }

    @Test
    void shouldValidateValidPayloadWithEsHnLocale() {
        final String json = """
                {
                  "transactionDate": "30 abril 2026",
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "es_HN",
                  "paymentTypeId": 3,
                  "receiptNumber": "PLANILLA-2026-04",
                  "note": "Cobro planilla abril",
                  "items": [
                    { "installmentId": 101, "loanId": 10, "amount": 333.33 },
                    { "installmentId": 102, "loanId": 10, "amount": "666.68" }
                  ]
                }
                """;

        final ValidatedPayrollBatchRequest parsed = validator.validateAndParse(json);

        assertEquals(LocalDate.of(2026, 4, 30), parsed.transactionDate());
        assertEquals(3L, parsed.paymentTypeId());
        assertEquals("PLANILLA-2026-04", parsed.receiptNumber());
        assertEquals("Cobro planilla abril", parsed.note());
        assertEquals(2, parsed.items().size());
        assertEquals(101L, parsed.items().get(0).installmentId());
        assertEquals(10L, parsed.items().get(0).loanId());
        assertEquals(new BigDecimal("333.33"), parsed.items().get(0).amount());
        assertEquals(new BigDecimal("666.68"), parsed.items().get(1).amount());
    }

    @Test
    void shouldValidateValidPayloadWithEnLocaleAndOptionalFieldsOmitted() {
        final String json = """
                {
                  "transactionDate": "2026-05-15",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 1,
                  "items": [
                    { "loanId": 25, "amount": 500 }
                  ]
                }
                """;

        final ValidatedPayrollBatchRequest parsed = validator.validateAndParse(json);

        assertEquals(LocalDate.of(2026, 5, 15), parsed.transactionDate());
        assertEquals(1L, parsed.paymentTypeId());
        assertNull(parsed.receiptNumber());
        assertNull(parsed.note());
        assertEquals(1, parsed.items().size());
        assertNull(parsed.items().get(0).installmentId());
        assertEquals(25L, parsed.items().get(0).loanId());
        assertEquals(new BigDecimal("500.00"), parsed.items().get(0).amount());
    }

    @Test
    void shouldRejectBlankJson() {
        assertThrows(InvalidJsonException.class, () -> validator.validateAndParse("   "));
    }

    @Test
    void shouldRejectUnsupportedTopLevelParameter() {
        final String json = """
                {
                  "transactionDate": "2026-04-30",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 1,
                  "unexpectedField": true,
                  "items": [{ "loanId": 1, "amount": 100.00 }]
                }
                """;

        assertThrows(UnsupportedParameterException.class, () -> validator.validateAndParse(json));
    }

    @Test
    void shouldRejectUnsupportedItemParameter() {
        final String json = """
                {
                  "transactionDate": "2026-04-30",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 1,
                  "items": [{ "loanId": 1, "amount": 100.00, "extra": "bad" }]
                }
                """;

        assertThrows(UnsupportedParameterException.class, () -> validator.validateAndParse(json));
    }

    @Test
    void shouldRejectAmountWithMoreThanTwoDecimals() {
        final String json = """
                {
                  "transactionDate": "2026-04-30",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 2,
                  "items": [{ "loanId": 1, "amount": 100.123 }]
                }
                """;

        final PlatformApiDataValidationException ex = assertThrows(PlatformApiDataValidationException.class,
                () -> validator.validateAndParse(json));
        assertTrue(ex.getErrors().stream().anyMatch(e -> "items[0].amount".equals(e.getParameterName())));
    }

    @Test
    void shouldRejectZeroAndNegativeAmounts() {
        final String json = """
                {
                  "transactionDate": "2026-04-30",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 2,
                  "items": [
                    { "loanId": 1, "amount": 0 },
                    { "loanId": 2, "amount": -50.25 }
                  ]
                }
                """;

        final PlatformApiDataValidationException ex = assertThrows(PlatformApiDataValidationException.class,
                () -> validator.validateAndParse(json));
        assertTrue(ex.getErrors().stream().anyMatch(e -> "items[0].amount".equals(e.getParameterName())));
        assertTrue(ex.getErrors().stream().anyMatch(e -> "items[1].amount".equals(e.getParameterName())));
    }

    @Test
    void shouldRejectEmptyItemsAndMissingPaymentTypeAndInvalidDate() {
        final String json = """
                {
                  "transactionDate": "99/99/2026",
                  "dateFormat": "dd/MM/yyyy",
                  "locale": "es_HN",
                  "items": []
                }
                """;

        final PlatformApiDataValidationException ex = assertThrows(PlatformApiDataValidationException.class,
                () -> validator.validateAndParse(json));
        assertTrue(ex.getErrors().stream().anyMatch(e -> "transactionDate".equals(e.getParameterName())));
        assertTrue(ex.getErrors().stream().anyMatch(e -> "paymentTypeId".equals(e.getParameterName())));
        assertTrue(ex.getErrors().stream().anyMatch(e -> "items".equals(e.getParameterName())));
    }
}
