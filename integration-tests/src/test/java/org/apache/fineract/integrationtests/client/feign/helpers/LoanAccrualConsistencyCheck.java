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
package org.apache.fineract.integrationtests.client.feign.helpers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.apache.fineract.client.models.GetLoansLoanIdResponse;
import org.apache.fineract.client.models.GetLoansLoanIdTransactions;
import org.apache.fineract.client.models.JournalEntryTransactionItem;

/**
 * Checks that the interest accruals of a periodic accrual loan agree with its journal entries.
 */
public final class LoanAccrualConsistencyCheck {

    private static final String ACCRUAL = "loanTransactionType.accrual";
    private static final String ACCRUAL_ADJUSTMENT = "loanTransactionType.accrualAdjustment";

    private LoanAccrualConsistencyCheck() {}

    /** Returns one message per broken rule, or an empty list when the loan is consistent. */
    public static List<String> findViolations(final GetLoansLoanIdResponse loan, final List<JournalEntryTransactionItem> journalEntries,
            final Long interestReceivableAccountId, final Long interestIncomeAccountId) {
        final List<String> violations = new ArrayList<>();
        BigDecimal netAccrued = BigDecimal.ZERO;
        for (final GetLoansLoanIdTransactions transaction : loan.getTransactions()) {
            final BigDecimal accrued = signedInterest(transaction);
            netAccrued = netAccrued.add(accrued);
            final String journalTransactionId = "L" + transaction.getId();
            final BigDecimal posted = netDebit(journalEntries, interestReceivableAccountId,
                    entry -> journalTransactionId.equals(entry.getTransactionId()));
            if (isAccrual(transaction) && posted.compareTo(accrued) != 0) {
                violations.add("Accrual " + transaction.getId() + " on " + transaction.getDate() + " has interest " + accrued
                        + " but posted " + posted + " to Interest Receivable");
            }
        }
        final BigDecimal income = netDebit(journalEntries, interestIncomeAccountId, entry -> true).negate();
        if (income.compareTo(netAccrued) != 0) {
            violations.add("Interest Income is " + income + " but the active accruals add up to " + netAccrued);
        }
        final BigDecimal receivable = netDebit(journalEntries, interestReceivableAccountId, entry -> true);
        if (Boolean.TRUE.equals(loan.getStatus().getClosed()) && receivable.signum() != 0) {
            violations.add("The loan is closed but Interest Receivable is " + receivable);
        }
        return violations;
    }

    private static boolean isAccrual(final GetLoansLoanIdTransactions transaction) {
        final String type = transaction.getType().getCode();
        return !Boolean.TRUE.equals(transaction.getManuallyReversed()) && (ACCRUAL.equals(type) || ACCRUAL_ADJUSTMENT.equals(type));
    }

    private static BigDecimal signedInterest(final GetLoansLoanIdTransactions transaction) {
        if (!isAccrual(transaction) || transaction.getInterestPortion() == null) {
            return BigDecimal.ZERO;
        }
        final BigDecimal interest = transaction.getInterestPortion();
        return ACCRUAL.equals(transaction.getType().getCode()) ? interest : interest.negate();
    }

    private static BigDecimal netDebit(final List<JournalEntryTransactionItem> journalEntries, final Long accountId,
            final Predicate<JournalEntryTransactionItem> filter) {
        return journalEntries.stream().filter(entry -> accountId.equals(entry.getGlAccountId())).filter(filter).map(entry -> {
            final BigDecimal amount = BigDecimal.valueOf(entry.getAmount());
            return "DEBIT".equals(entry.getEntryType().getValue()) ? amount : amount.negate();
        }).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
