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
package org.apache.fineract.portfolio.loanaccount.rediscount.domain;

import java.util.Locale;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;

public enum LoanRediscountPrepaymentStrategy {

    SYNC_CLIENT_SCHEDULE, //
    REDUCE_TERM, //
    REDUCE_INSTALLMENT;

    public static LoanRediscountPrepaymentStrategy fromString(final String raw) {
        if (StringUtils.isBlank(raw)) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.prepayment.strategy.required",
                    "Prepayment recalculation strategy is required");
        }
        try {
            return LoanRediscountPrepaymentStrategy.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new GeneralPlatformDomainRuleException("error.msg.loan.rediscount.invalid.prepayment.strategy",
                    "Unsupported rediscount prepayment recalculation strategy: " + raw, raw);
        }
    }
}
