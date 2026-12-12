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

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoanRediscountObligationRepository extends JpaRepository<LoanRediscountObligation, Long> {

    Optional<LoanRediscountObligation> findByLoanId(Long loanId);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            WHERE o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatuses(@Param("statuses") Collection<Integer> statuses);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            WHERE o.fund.id = :fundId
              AND o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatusesAndFundId(@Param("statuses") Collection<Integer> statuses, @Param("fundId") Long fundId);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            JOIN o.loan l
            WHERE l.loanProduct.id = :productId
              AND o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatusesAndProductId(@Param("statuses") Collection<Integer> statuses,
            @Param("productId") Long productId);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            JOIN o.loan l
            WHERE o.fund.id = :fundId
              AND l.loanProduct.id = :productId
              AND o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatusesAndFundIdAndProductId(@Param("statuses") Collection<Integer> statuses,
            @Param("fundId") Long fundId, @Param("productId") Long productId);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            JOIN o.loan l
            JOIN l.client c
            JOIN c.clientType ct
            WHERE ct.id = :clientTypeId
              AND o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatusesAndClientTypeId(@Param("statuses") Collection<Integer> statuses,
            @Param("clientTypeId") Long clientTypeId);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            JOIN o.loan l
            JOIN l.client c
            JOIN c.clientType ct
            WHERE o.fund.id = :fundId
              AND ct.id = :clientTypeId
              AND o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatusesAndFundIdAndClientTypeId(@Param("statuses") Collection<Integer> statuses,
            @Param("fundId") Long fundId, @Param("clientTypeId") Long clientTypeId);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            JOIN o.loan l
            JOIN l.client c
            JOIN c.clientType ct
            WHERE l.loanProduct.id = :productId
              AND ct.id = :clientTypeId
              AND o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatusesAndProductIdAndClientTypeId(@Param("statuses") Collection<Integer> statuses,
            @Param("productId") Long productId, @Param("clientTypeId") Long clientTypeId);

    @Query("""
            SELECT o FROM LoanRediscountObligation o
            JOIN o.loan l
            JOIN l.client c
            JOIN c.clientType ct
            WHERE o.fund.id = :fundId
              AND l.loanProduct.id = :productId
              AND ct.id = :clientTypeId
              AND o.statusEnum IN :statuses
            ORDER BY o.id ASC
            """)
    List<LoanRediscountObligation> findByStatusesAndFundIdAndProductIdAndClientTypeId(@Param("statuses") Collection<Integer> statuses,
            @Param("fundId") Long fundId, @Param("productId") Long productId, @Param("clientTypeId") Long clientTypeId);

    default List<LoanRediscountObligation> findFiltered(final Long fundId, final Long productId, final Collection<Integer> statuses) {
        if (fundId != null && productId != null) {
            return findByStatusesAndFundIdAndProductId(statuses, fundId, productId);
        }
        if (fundId != null) {
            return findByStatusesAndFundId(statuses, fundId);
        }
        if (productId != null) {
            return findByStatusesAndProductId(statuses, productId);
        }
        return findByStatuses(statuses);
    }

    default List<LoanRediscountObligation> findFilteredWithClientType(final Long fundId, final Long productId, final Long clientTypeId,
            final Collection<Integer> statuses) {
        if (clientTypeId == null) {
            return findFiltered(fundId, productId, statuses);
        }
        if (fundId != null && productId != null) {
            return findByStatusesAndFundIdAndProductIdAndClientTypeId(statuses, fundId, productId, clientTypeId);
        }
        if (fundId != null) {
            return findByStatusesAndFundIdAndClientTypeId(statuses, fundId, clientTypeId);
        }
        if (productId != null) {
            return findByStatusesAndProductIdAndClientTypeId(statuses, productId, clientTypeId);
        }
        return findByStatusesAndClientTypeId(statuses, clientTypeId);
    }
}
