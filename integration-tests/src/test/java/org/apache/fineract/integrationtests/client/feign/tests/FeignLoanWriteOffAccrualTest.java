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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import org.apache.fineract.client.models.GetLoansLoanIdResponse;
import org.apache.fineract.client.models.GetLoansLoanIdTransactions;
import org.apache.fineract.client.models.PostLoanProductsRequest;
import org.apache.fineract.client.models.PostLoansRequest;
import org.apache.fineract.integrationtests.client.feign.FeignLoanTestBase;
import org.apache.fineract.integrationtests.client.feign.helpers.LoanAccrualConsistencyCheck;
import org.apache.fineract.integrationtests.client.feign.modules.LoanRequestBuilders;
import org.apache.fineract.integrationtests.client.feign.modules.LoanTestData;
import org.junit.jupiter.api.Test;

public class FeignLoanWriteOffAccrualTest extends FeignLoanTestBase {

    private static final double PRINCIPAL = 1000.0;
    private static final double YEARLY_INTEREST_RATE = 12.0;
    private static final String DISBURSEMENT_DATE = "01 January 2026";
    private static final String ACCRUAL_DATE = "01 March 2026";
    private static final String CLOSURE_DATE = "15 March 2026";

    @Test
    void writeOffOfCumulativeLoanWithoutEarlierAccruals() {
        final Long loanId = createDisbursedLoan(fourInstallmentsCumulative(), false);
        writeOffAndVerifyAccruals(loanId);
    }

    @Test
    void writeOffOfCumulativeLoanWithEarlierAccruals() {
        final Long loanId = createDisbursedLoan(fourInstallmentsCumulative(), false);
        runAt(ACCRUAL_DATE, () -> runPeriodicAccrualAccounting(ACCRUAL_DATE));
        writeOffAndVerifyAccruals(loanId);
    }

    @Test
    void writeOffOfCumulativeLoanWithInterestRecalculationAndEarlierAccruals() {
        final Long loanId = createDisbursedLoan(fourInstallmentsCumulativeWithInterestRecalculation()
                .interestCalculationPeriodType(LoanTestData.InterestCalculationPeriodType.DAILY), false);
        runAt(ACCRUAL_DATE, () -> runPeriodicAccrualAccounting(ACCRUAL_DATE));
        writeOffAndVerifyAccruals(loanId);
    }

    @Test
    void writeOffOfProgressiveLoanWithEarlierAccruals() {
        final Long loanId = createDisbursedLoan(fourInstallmentsProgressiveWithAdvancedAllocation(), true);
        runAt(ACCRUAL_DATE, () -> runPeriodicAccrualAccounting(ACCRUAL_DATE));
        writeOffAndVerifyAccruals(loanId);
    }

    /** Control for the check itself: a full repayment does book the final accrual. */
    @Test
    void payoffOfCumulativeLoanWithEarlierAccruals() {
        final Long loanId = createDisbursedLoan(fourInstallmentsCumulative(), false);
        runAt(ACCRUAL_DATE, () -> runPeriodicAccrualAccounting(ACCRUAL_DATE));
        runAt(CLOSURE_DATE, () -> {
            addRepaymentForLoan(loanId, getLoanDetails(loanId).getSummary().getTotalOutstanding().doubleValue(), CLOSURE_DATE);
            final GetLoansLoanIdResponse loan = getLoanDetails(loanId);
            assertTrue(loan.getStatus().getClosedObligationsMet(), describeTransactions(loan));
            verifyAccruals(loan);
        });
    }

    private void writeOffAndVerifyAccruals(final Long loanId) {
        runAt(CLOSURE_DATE, () -> {
            writeOffLoan(loanId, CLOSURE_DATE);
            final GetLoansLoanIdResponse loan = getLoanDetails(loanId);
            assertTrue(loan.getStatus().getClosedWrittenOff(), describeTransactions(loan));
            verifyAccruals(loan);
        });
    }

    private void verifyAccruals(final GetLoansLoanIdResponse loan) {
        final List<String> violations = LoanAccrualConsistencyCheck.findViolations(loan,
                journalHelper.getJournalEntriesForLoan(loan.getId()).getPageItems(), getAssetAccountId("interestReceivable"),
                getIncomeAccountId("interestIncome"));
        assertEquals(List.of(), violations, describeTransactions(loan));
    }

    private Long createDisbursedLoan(final PostLoanProductsRequest product, final boolean progressive) {
        final Long[] loanId = new Long[1];
        runAt(DISBURSEMENT_DATE, () -> {
            final Long clientId = createClient(DISBURSEMENT_DATE);
            final Long productId = createLoanProduct(product);
            final PostLoansRequest application = progressive
                    ? LoanRequestBuilders.applyProgressiveLoan(clientId, productId, DISBURSEMENT_DATE, PRINCIPAL, 4, YEARLY_INTEREST_RATE)
                    : LoanRequestBuilders.applyCumulativeLoan(clientId, productId, DISBURSEMENT_DATE, PRINCIPAL, 4, YEARLY_INTEREST_RATE);
            loanId[0] = applyForLoan(application);
            approveLoan(loanId[0], LoanRequestBuilders.approveLoan(PRINCIPAL, DISBURSEMENT_DATE));
            disburseLoan(loanId[0], BigDecimal.valueOf(PRINCIPAL), DISBURSEMENT_DATE);
        });
        return loanId[0];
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
