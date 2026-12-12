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
package org.apache.fineract.portfolio.loanaccount.rediscount.service;

import java.time.LocalDate;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchPayResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchRateChangeResultData;

public interface LoanRediscountWritePlatformService {

    void createObligationOnDisbursement(Loan loan, LocalDate disbursementDate, boolean simultaneous);

    void validateCanUndoLoanDisbursal(Loan loan);

    void handleUndoLoanDisbursal(Loan loan);

    CommandProcessingResult activateObligation(Long loanId, JsonCommand command);

    CommandProcessingResult payInstallments(Long loanId, JsonCommand command);

    CommandProcessingResult prepayObligation(Long loanId, JsonCommand command);

    CommandProcessingResult undoTransaction(Long loanId, Long txId);

    CommandProcessingResult changeRate(Long loanId, JsonCommand command);

    CommandProcessingResult changeClientRate(Long loanId, JsonCommand command);

    RediscountBatchPayResultData batchPayInstallments(JsonCommand command);

    RediscountBatchRateChangeResultData batchChangeRate(JsonCommand command);

    RediscountBatchRateChangeResultData batchChangeClientRate(JsonCommand command);
}
