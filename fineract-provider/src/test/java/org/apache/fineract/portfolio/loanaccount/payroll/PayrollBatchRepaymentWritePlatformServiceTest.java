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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.gson.JsonElement;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResultBuilder;
import org.apache.fineract.infrastructure.core.domain.ExternalId;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionType;
import org.apache.fineract.portfolio.loanaccount.payroll.data.PayrollBatchRepaymentResultData;
import org.apache.fineract.portfolio.loanaccount.payroll.service.PayrollBatchRepaymentWritePlatformServiceImpl;
import org.apache.fineract.portfolio.loanaccount.payroll.validator.PayrollBatchRepaymentValidator;
import org.apache.fineract.portfolio.loanaccount.service.LoanWritePlatformService;
import org.apache.fineract.portfolio.loanproduct.domain.LoanProduct;
import org.apache.fineract.useradministration.domain.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Transactional;

class PayrollBatchRepaymentWritePlatformServiceTest {

    private PlatformSecurityContext context;
    private LoanRepositoryWrapper loanRepositoryWrapper;
    private LoanWritePlatformService loanWritePlatformService;
    private FromJsonHelper fromJsonHelper;
    private PayrollBatchRepaymentWritePlatformServiceImpl writeService;

    @BeforeEach
    void setUp() {
        context = mock(PlatformSecurityContext.class);
        loanRepositoryWrapper = mock(LoanRepositoryWrapper.class);
        loanWritePlatformService = mock(LoanWritePlatformService.class);
        fromJsonHelper = new FromJsonHelper();
        final PayrollBatchRepaymentValidator validator = new PayrollBatchRepaymentValidator(fromJsonHelper);
        writeService = new PayrollBatchRepaymentWritePlatformServiceImpl(context, validator, loanRepositoryWrapper,
                loanWritePlatformService, fromJsonHelper);

        final AppUser user = mock(AppUser.class);
        final Office userOffice = mock(Office.class);
        when(userOffice.getHierarchy()).thenReturn(".1.");
        when(user.getOffice()).thenReturn(userOffice);
        when(context.authenticatedUser()).thenReturn(user);
    }

    @Test
    void shouldDeclareTransactionalWithRollbackForException() throws NoSuchMethodException {
        final Method method = PayrollBatchRepaymentWritePlatformServiceImpl.class.getMethod("batchRepay", JsonCommand.class);
        final Transactional tx = method.getAnnotation(Transactional.class);
        assertNotNull(tx);
        assertEquals(1, tx.rollbackFor().length);
        assertEquals(Exception.class, tx.rollbackFor()[0]);
    }

    @Test
    void shouldGroupTwoInstallmentsWithOddCentsIntoSingleLoanRepayment() {
        final Loan loan10 = mockLoan(10L, "LN-000010", "Ana Maria Lopez", ".1.2.");
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(10L)).thenReturn(loan10);

        final CommandProcessingResult txResult = new CommandProcessingResultBuilder().withEntityId(9001L).withLoanId(10L).build();
        when(loanWritePlatformService.makeLoanRepayment(eq(LoanTransactionType.REPAYMENT), eq(10L), any(JsonCommand.class), eq(false)))
                .thenReturn(txResult);

        final String payload = """
                {
                  "transactionDate": "30 abril 2026",
                  "dateFormat": "dd MMMM yyyy",
                  "locale": "es_HN",
                  "paymentTypeId": 5,
                  "receiptNumber": "PLN-2026-04",
                  "note": "Deduccion planilla abril",
                  "items": [
                    { "installmentId": 101, "loanId": 10, "amount": 333.33 },
                    { "installmentId": 102, "loanId": 10, "amount": 666.68 }
                  ]
                }
                """;

        final PayrollBatchRepaymentResultData result = writeService.batchRepay(toCommand(payload));

        final ArgumentCaptor<JsonCommand> childCmdCaptor = ArgumentCaptor.forClass(JsonCommand.class);
        verify(loanWritePlatformService, times(1)).makeLoanRepayment(eq(LoanTransactionType.REPAYMENT), eq(10L), childCmdCaptor.capture(),
                eq(false));

        final JsonCommand childCmd = childCmdCaptor.getValue();
        assertEquals("2026-04-30", childCmd.stringValueOfParameterNamed("transactionDate"));
        assertEquals("1000.01", childCmd.stringValueOfParameterNamed("transactionAmount"));
        assertEquals(5L, childCmd.longValueOfParameterNamed("paymentTypeId"));
        assertEquals("PLN-2026-04", childCmd.stringValueOfParameterNamed("receiptNumber"));
        assertEquals("Deduccion planilla abril", childCmd.stringValueOfParameterNamed("note"));
        assertEquals("yyyy-MM-dd", childCmd.dateFormat());
        assertEquals("en", childCmd.locale());

        assertEquals(LocalDate.of(2026, 4, 30), result.getTransactionDate());
        assertEquals(5L, result.getPaymentTypeId());
        assertEquals("PLN-2026-04", result.getReceiptNumber());
        assertEquals(2, result.getInstallmentsSelected());
        assertEquals(1, result.getLoansProcessed());
        assertEquals(new BigDecimal("1000.01"), result.getTotalAmount());
        assertEquals(1, result.getTransactions().size());
        assertEquals(9001L, result.getTransactions().get(0).getTransactionId());
        assertEquals(new BigDecimal("1000.01"), result.getTransactions().get(0).getAmount());
    }

    @Test
    void shouldSupportPartialRepaymentAndMultipleLoans() {
        final Loan loan1 = mockLoan(1L, "LN-001", "Carlos Ruiz", ".1.");
        final Loan loan2 = mockLoan(2L, "LN-002", "Elena Gomez", ".1.3.");
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(1L)).thenReturn(loan1);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(2L)).thenReturn(loan2);

        when(loanWritePlatformService.makeLoanRepayment(eq(LoanTransactionType.REPAYMENT), eq(1L), any(JsonCommand.class), eq(false)))
                .thenReturn(new CommandProcessingResultBuilder().withEntityId(501L).withLoanId(1L).build());
        when(loanWritePlatformService.makeLoanRepayment(eq(LoanTransactionType.REPAYMENT), eq(2L), any(JsonCommand.class), eq(false)))
                .thenReturn(new CommandProcessingResultBuilder().withEntityId(502L).withLoanId(2L).build());

        final String payload = """
                {
                  "transactionDate": "2026-04-30",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 2,
                  "items": [
                    { "installmentId": 11, "loanId": 1, "amount": 125.50 },
                    { "installmentId": 22, "loanId": 2, "amount": 400.00 }
                  ]
                }
                """;

        final PayrollBatchRepaymentResultData result = writeService.batchRepay(toCommand(payload));

        assertEquals(2, result.getInstallmentsSelected());
        assertEquals(2, result.getLoansProcessed());
        assertEquals(new BigDecimal("525.50"), result.getTotalAmount());
        assertEquals(501L, result.getTransactions().get(0).getTransactionId());
        assertEquals(502L, result.getTransactions().get(1).getTransactionId());
    }

    @Test
    void shouldAbortAtomicallyWithContextualMessageWhenSecondLoanFails() {
        final Loan loan1 = mockLoan(1L, "LN-001", "Cliente Uno", ".1.");
        final Loan loan2 = mockLoan(2L, "LN-002", "Cliente Dos", ".1.");
        final Loan loan3 = mockLoan(3L, "LN-003", "Cliente Tres", ".1.");
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(1L)).thenReturn(loan1);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(2L)).thenReturn(loan2);
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(3L)).thenReturn(loan3);

        when(loanWritePlatformService.makeLoanRepayment(eq(LoanTransactionType.REPAYMENT), eq(1L), any(JsonCommand.class), eq(false)))
                .thenReturn(new CommandProcessingResultBuilder().withEntityId(701L).withLoanId(1L).build());
        when(loanWritePlatformService.makeLoanRepayment(eq(LoanTransactionType.REPAYMENT), eq(2L), any(JsonCommand.class), eq(false)))
                .thenThrow(new GeneralPlatformDomainRuleException("error.msg.loan.repayment.before.disbursement",
                        "Transaction date cannot be before disbursement date"));

        final String payload = """
                {
                  "transactionDate": "2026-04-30",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 2,
                  "items": [
                    { "loanId": 1, "amount": 200.00 },
                    { "loanId": 2, "amount": 300.00 },
                    { "loanId": 3, "amount": 400.00 }
                  ]
                }
                """;

        final GeneralPlatformDomainRuleException ex = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> writeService.batchRepay(toCommand(payload)));

        assertEquals("error.msg.payroll.batch.repayment.failed", ex.getGlobalisationMessageCode());
        assertTrue(ex.getDefaultUserMessage().contains("LN-002"));
        assertTrue(ex.getDefaultUserMessage().contains("Cliente Dos"));
        assertTrue(ex.getDefaultUserMessage().contains("Transaction date cannot be before disbursement date"));
        verify(loanWritePlatformService, never()).makeLoanRepayment(eq(LoanTransactionType.REPAYMENT), eq(3L), any(JsonCommand.class),
                eq(false));
    }

    @Test
    void shouldRejectLoanOutsideAuthenticatedUserOfficeHierarchy() {
        final AppUser branchUser = mock(AppUser.class);
        final Office branchOffice = mock(Office.class);
        when(branchOffice.getHierarchy()).thenReturn(".1.3.");
        when(branchUser.getOffice()).thenReturn(branchOffice);
        when(context.authenticatedUser()).thenReturn(branchUser);

        final Loan foreignLoan = mockLoan(99L, "LN-FOREIGN", "Externo", ".1.4.");
        when(loanRepositoryWrapper.findOneWithNotFoundDetection(99L)).thenReturn(foreignLoan);

        final String payload = """
                {
                  "transactionDate": "2026-04-30",
                  "dateFormat": "yyyy-MM-dd",
                  "locale": "en",
                  "paymentTypeId": 2,
                  "items": [
                    { "loanId": 99, "amount": 150.00 }
                  ]
                }
                """;

        final GeneralPlatformDomainRuleException ex = assertThrows(GeneralPlatformDomainRuleException.class,
                () -> writeService.batchRepay(toCommand(payload)));

        assertEquals("error.msg.payroll.batch.repayment.office.access.denied", ex.getGlobalisationMessageCode());
        assertTrue(ex.getDefaultUserMessage().contains("LN-FOREIGN"));
        verify(loanWritePlatformService, never()).makeLoanRepayment(any(), any(), any(), eq(false));
    }

    private JsonCommand toCommand(final String json) {
        final JsonElement parsed = fromJsonHelper.parse(json);
        return JsonCommand.from(json, parsed, fromJsonHelper, "LOAN", null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }

    private Loan mockLoan(final Long id, final String accountNo, final String clientName, final String officeHierarchy) {
        final Loan loan = mock(Loan.class);
        final Client client = mock(Client.class);
        final Office office = mock(Office.class);
        final LoanProduct product = mock(LoanProduct.class);
        when(client.getId()).thenReturn(id * 10);
        when(client.getDisplayName()).thenReturn(clientName);
        when(office.getHierarchy()).thenReturn(officeHierarchy);
        when(product.getId()).thenReturn(1L);
        when(loan.getId()).thenReturn(id);
        when(loan.getAccountNumber()).thenReturn(accountNo);
        when(loan.getClient()).thenReturn(client);
        when(loan.getOffice()).thenReturn(office);
        when(loan.loanProduct()).thenReturn(product);
        when(loan.getExternalId()).thenReturn(ExternalId.empty());
        return loan;
    }
}
