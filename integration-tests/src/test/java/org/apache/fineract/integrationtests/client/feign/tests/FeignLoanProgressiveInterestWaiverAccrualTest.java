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
import java.time.LocalDate;
import java.util.List;
import org.apache.fineract.client.models.GetLoansLoanIdResponse;
import org.apache.fineract.client.models.GetLoansLoanIdTransactions;
import org.apache.fineract.integrationtests.client.feign.FeignLoanTestBase;
import org.apache.fineract.integrationtests.client.feign.modules.LoanTestData;
import org.apache.fineract.integrationtests.client.feign.modules.LoanTestData.RepaymentFrequencyType;
import org.junit.jupiter.api.Test;

public class FeignLoanProgressiveInterestWaiverAccrualTest extends FeignLoanTestBase {

    private static final double PRINCIPAL = 1000.0;
    private static final double WAIVED = 5.0;

    @Test
    void waiverBeforeAnyAccrualLeavesNoInterestReceivableAfterPayoff() {
        verifyInterestReceivableIsZeroAfterPayoff(false);
    }

    @Test
    void waiverAfterAccrualLeavesNoInterestReceivableAfterPayoff() {
        verifyInterestReceivableIsZeroAfterPayoff(true);
    }

    private void verifyInterestReceivableIsZeroAfterPayoff(final boolean accrueBeforeWaiver) {
        final Long[] loanId = new Long[1];
        runAt("01 January 2026", () -> {
            final Long clientId = createClient();
            final Long productId = createLoanProduct(create4IProgressive().isInterestRecalculationEnabled(false));
            loanId[0] = applyForLoan(applyLoanRequest(clientId, productId, "01 January 2026", PRINCIPAL, 4)
                    .transactionProcessingStrategyCode(LoanTestData.TransactionProcessingStrategyCode.ADVANCED_PAYMENT_ALLOCATION_STRATEGY)
                    .repaymentEvery(1).loanTermFrequency(4).repaymentFrequencyType(RepaymentFrequencyType.MONTHS)
                    .loanTermFrequencyType(RepaymentFrequencyType.MONTHS).interestRatePerPeriod(BigDecimal.valueOf(24.0))
                    .interestCalculationPeriodType(LoanTestData.InterestCalculationPeriodType.DAILY));
            approveLoan(loanId[0], approveLoanRequest(PRINCIPAL, "01 January 2026"));
            disburseLoan(loanId[0], BigDecimal.valueOf(PRINCIPAL), "01 January 2026");
        });
        runAt("03 February 2026", () -> {
            if (accrueBeforeWaiver) {
                executeInlineCOB(List.of(loanId[0]));
            }
            addInterestWaiver(loanId[0], waiveInterest(WAIVED, "03 February 2026"));
        });
        runAt("15 February 2026", () -> verifyPrepayAmountByRepayment(loanId[0], "15 February 2026"));
        runAt("16 February 2026", () -> {
            executeInlineCOB(List.of(loanId[0]));
            final GetLoansLoanIdResponse loan = getLoanDetails(loanId[0]);
            assertThat(loan.getStatus().getClosedObligationsMet()).as(describeTransactions(loan)).isTrue();
            assertThat(interimJournalBalance(loanId[0], getAssetAccountId("interestReceivable"), LocalDate.of(2026, 2, 16), true))
                    .as(describeTransactions(loan)).isZero();
        });
    }

    private static String describeTransactions(final GetLoansLoanIdResponse loan) {
        final StringBuilder description = new StringBuilder("transactions:");
        for (final GetLoansLoanIdTransactions transaction : loan.getTransactions()) {
            description.append(System.lineSeparator()).append(transaction.getId()).append(' ').append(transaction.getDate()).append(' ')
                    .append(transaction.getType().getCode()).append(" amount=").append(transaction.getAmount()).append(" interest=")
                    .append(transaction.getInterestPortion()).append(" reversed=").append(transaction.getManuallyReversed());
        }
        return description.toString();
    }
}
