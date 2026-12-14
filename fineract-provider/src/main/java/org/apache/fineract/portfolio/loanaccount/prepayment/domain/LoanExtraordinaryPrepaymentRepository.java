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
package org.apache.fineract.portfolio.loanaccount.prepayment.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoanExtraordinaryPrepaymentRepository extends JpaRepository<LoanExtraordinaryPrepayment, Long> {

    Optional<LoanExtraordinaryPrepayment> findByLoanTransactionId(Long loanTransactionId);

    boolean existsByLoanTransactionId(Long loanTransactionId);

    boolean existsByLoanTransactionIdAndReversedFalse(Long loanTransactionId);

    List<LoanExtraordinaryPrepayment> findByLoanIdAndReversedFalseOrderByTransactionDateDescIdDesc(Long loanId);

    @Query("""
            SELECT COUNT(p)
            FROM LoanExtraordinaryPrepayment p
            WHERE p.loanId = :loanId
              AND p.reversed = false
              AND p.transactionDate > :activityDate
            """)
    long countActiveAfterDate(@Param("loanId") Long loanId, @Param("activityDate") LocalDate activityDate);

    default boolean existsActiveAfterDate(Long loanId, LocalDate activityDate) {
        return countActiveAfterDate(loanId, activityDate) > 0;
    }
}
