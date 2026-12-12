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
package org.apache.fineract.portfolio.loanaccount.rediscount.data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class RediscountBatchRateChangeResultData {

    private final LocalDate effectiveFromDate;
    private final BigDecimal newFundingAnnualRate;
    private final BigDecimal newClientAnnualRate;
    private final boolean passToClient;
    private final int matchedCount;
    private final int updatedCount;
    private final int skippedCount;
    private final List<Long> updatedLoanIds;

    public RediscountBatchRateChangeResultData(final LocalDate effectiveFromDate, final BigDecimal newFundingAnnualRate,
            final boolean passToClient, final int matchedCount, final int updatedCount, final int skippedCount,
            final List<Long> updatedLoanIds) {
        this(effectiveFromDate, newFundingAnnualRate, null, passToClient, matchedCount, updatedCount, skippedCount, updatedLoanIds);
    }
}
