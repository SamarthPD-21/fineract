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
package org.apache.fineract.integrationtests.client.feign.tests;

import java.math.BigDecimal;
import java.util.List;
import org.apache.fineract.client.models.GetLoansLoanIdResponse;
import org.apache.fineract.client.models.GetLoansLoanIdTransactions;
import org.apache.fineract.integrationtests.client.feign.FeignLoanTestBase;
import org.apache.fineract.integrationtests.client.feign.modules.LoanTestData;
import org.apache.fineract.integrationtests.client.feign.modules.LoanTestData.RepaymentFrequencyType;
import org.junit.jupiter.api.Test;

public class FeignLoanReAgeAccruedInterestTest extends FeignLoanTestBase {

    private static final String ACCRUAL = "loanTransactionType.accrual";
    private static final String ACCRUAL_ADJUSTMENT = "loanTransactionType.accrualAdjustment";

    @Test
    void reAgeOfTwoOverdueInstallmentsAccruesSameInterestAsLoanThatWasNotReAged() {
        final Long[] loanIds = new Long[2];
        runAt("01 January 2026", () -> {
            final Long clientId = createClient();
            final Long loanProductId = createLoanProduct(
                    create4IProgressive().numberOfRepayments(6).repaymentEvery(1).repaymentFrequencyType(RepaymentFrequencyType.MONTHS_L));
            loanIds[0] = createDisbursedLoan(clientId, loanProductId);
            loanIds[1] = createDisbursedLoan(clientId, loanProductId);
        });
        runAt("02 January 2026", () -> executeInlineCOB(List.of(loanIds)));
        runAt("15 March 2026", () -> {
            executeInlineCOB(List.of(loanIds));
            reAgeLoan(loanIds[0], RepaymentFrequencyType.MONTHS_STRING, 1, "01 April 2026", 5, "EQUAL_AMORTIZATION_PAYABLE_INTEREST");
        });
        runAt("16 March 2026", () -> {
            executeInlineCOB(List.of(loanIds));
            final BigDecimal expected = netAccruedInterest(getLoanDetails(loanIds[1]));
            assertThat(expected).isPositive();
            final GetLoansLoanIdResponse reAged = getLoanDetails(loanIds[0]);
            assertThat(netAccruedInterest(reAged)).as(describeTransactions(reAged)).isEqualByComparingTo(expected);
        });
    }

    private static String describeTransactions(final GetLoansLoanIdResponse loan) {
        final StringBuilder description = new StringBuilder("transactions of the re-aged loan:");
        for (final GetLoansLoanIdTransactions transaction : loan.getTransactions()) {
            description.append(System.lineSeparator()).append(transaction.getId()).append(' ').append(transaction.getDate()).append(' ')
                    .append(transaction.getType().getCode()).append(" amount=").append(transaction.getAmount()).append(" interest=")
                    .append(transaction.getInterestPortion()).append(" reversed=").append(transaction.getManuallyReversed());
        }
        return description.toString();
    }

    private Long createDisbursedLoan(final Long clientId, final Long loanProductId) {
        final double amount = 6000.0;
        final Long loanId = applyForLoan(applyLoanRequest(clientId, loanProductId, "01 January 2026", amount, 6)
                .transactionProcessingStrategyCode(LoanTestData.TransactionProcessingStrategyCode.ADVANCED_PAYMENT_ALLOCATION_STRATEGY)
                .repaymentEvery(1).loanTermFrequency(6).repaymentFrequencyType(RepaymentFrequencyType.MONTHS)
                .loanTermFrequencyType(RepaymentFrequencyType.MONTHS).interestRatePerPeriod(BigDecimal.valueOf(10.0))
                .interestCalculationPeriodType(LoanTestData.InterestCalculationPeriodType.DAILY));
        approveLoan(loanId, approveLoanRequest(amount, "01 January 2026"));
        disburseLoan(loanId, BigDecimal.valueOf(amount), "01 January 2026");
        return loanId;
    }

    private static BigDecimal netAccruedInterest(final GetLoansLoanIdResponse loan) {
        BigDecimal total = BigDecimal.ZERO;
        for (final GetLoansLoanIdTransactions transaction : loan.getTransactions()) {
            if (Boolean.TRUE.equals(transaction.getManuallyReversed()) || transaction.getInterestPortion() == null) {
                continue;
            }
            final String type = transaction.getType().getCode();
            if (ACCRUAL.equals(type)) {
                total = total.add(transaction.getInterestPortion());
            } else if (ACCRUAL_ADJUSTMENT.equals(type)) {
                total = total.subtract(transaction.getInterestPortion());
            }
        }
        return total;
    }
}
