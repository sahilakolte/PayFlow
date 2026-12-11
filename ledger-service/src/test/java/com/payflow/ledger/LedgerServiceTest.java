package com.payflow.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.payflow.ledger.LedgerRulesTest.e;
import static com.payflow.ledger.LedgerRulesTest.txn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LedgerServiceTest {

    private final LedgerRepository repo = mock(LedgerRepository.class);
    private final LedgerService service = new LedgerService(repo, Set.of("platform:card_receivable"));

    private final Model.Transaction stored = new Model.Transaction(1, "ref", "capture", "inr", null, OffsetDateTime.now(),
            List.of(new Model.Entry("a", "debit", 100, "inr"), new Model.Entry("b", "credit", 100, "inr")));

    @Test
    void unbalancedNeverHitsTheDb() {
        assertThatThrownBy(() -> service.post(txn(e("a", "debit", 100), e("b", "credit", 1))))
                .isInstanceOf(ResponseStatusException.class);
        verify(repo, never()).insertTransaction(any());
    }

    @Test
    void retryReturnsExistingTransaction() {
        when(repo.insertTransaction(any())).thenReturn(Optional.empty());
        when(repo.findByReference("ref")).thenReturn(Optional.of(stored));

        var r = service.post(txn(e("a", "debit", 100), e("b", "credit", 100)));
        assertThat(r.created()).isFalse();
        assertThat(r.transaction().id()).isEqualTo(1);
    }

    @Test
    void sameReferenceDifferentEntriesIsConflict() {
        when(repo.insertTransaction(any())).thenReturn(Optional.empty());
        when(repo.findByReference("ref")).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.post(txn(e("a", "debit", 200), e("b", "credit", 200))))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void integrityFailsWhenTotalsDiffer() {
        when(repo.totals()).thenReturn(Map.of("transaction_count", 1L, "entry_count", 2L,
                "total_debits", 100L, "total_credits", 90L));
        when(repo.unbalancedReferences()).thenReturn(List.of("ref"));
        when(repo.transactionsWithoutEntries()).thenReturn(List.of());

        assertThat(service.integrity().get("balanced")).isEqualTo(false);
    }

    @Test
    void assetAccountsAreDebitNormal() {
        when(repo.accountTotals(null)).thenReturn(List.of(
                new LedgerRepository.AccountTotal("platform:card_receivable", "inr", 1000, 200),
                new LedgerRepository.AccountTotal("merchant:m:balance", "inr", 200, 900)));
        var rows = service.accounts();
        assertThat(rows.get(0).get("balance")).isEqualTo(800L);
        assertThat(rows.get(1).get("balance")).isEqualTo(700L);
    }
}
