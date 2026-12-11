package com.payflow.payments.service;

import com.payflow.payments.PayflowProperties;
import com.payflow.payments.api.ApiException;
import com.payflow.payments.api.Requests;
import com.payflow.payments.infra.Outbox;
import com.payflow.payments.model.Merchant;
import com.payflow.payments.model.PaymentIntent;
import com.payflow.payments.model.PaymentIntentRepository;
import com.payflow.payments.model.Refund;
import com.payflow.payments.model.RefundRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Year;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentServiceTest {

    private final Merchant merchant = new Merchant("mer_1", "Test", "hash", "http://hook");
    private final int nextYear = Year.now().getValue() + 1;

    private PaymentIntentRepository payments;
    private RefundRepository refunds;
    private RiskClient risk;
    private Outbox outbox;
    private PaymentService service;
    private Map<String, PaymentIntent> store;
    // ledger postings the service asked us to send, in order
    private List<LedgerPostings.Transaction> postings;

    @BeforeEach
    void setUp() {
        payments = mock(PaymentIntentRepository.class);
        refunds = mock(RefundRepository.class);
        risk = mock(RiskClient.class);
        outbox = mock(Outbox.class);
        store = new HashMap<>();
        postings = new ArrayList<>();

        when(payments.save(any())).thenAnswer(i -> {
            PaymentIntent p = i.getArgument(0);
            store.put(p.getId(), p);
            return p;
        });
        when(payments.lockById(anyString(), anyString())).thenAnswer(i -> Optional.ofNullable(store.get(i.getArgument(0))));
        when(refunds.save(any())).thenAnswer(i -> i.getArgument(0));
        when(risk.score(any(), any(), any())).thenReturn(new RiskClient.Verdict("allow", 10, List.of()));
        org.mockito.Mockito.doAnswer(i -> {
            if (Outbox.LEDGER.equals(i.getArgument(0))) {
                postings.add(i.getArgument(2));
            }
            return null;
        }).when(outbox).add(anyString(), anyString(), any());

        var props = new PayflowProperties("http://ledger", new PayflowProperties.Risk(false, ""), 100, 290, 30,
                List.of(), new PayflowProperties.Seed("k", "u"));
        service = new PaymentService(payments, refunds, new CardNetwork(), risk, outbox, props);
    }

    private Requests.Card card(String number) {
        return new Requests.Card(number, 12, nextYear, "123", "IN");
    }

    private Requests.CreatePayment create(long amount, String captureMethod, String cardNumber) {
        return new Requests.CreatePayment(amount, "inr", captureMethod, "test", "a@b.com",
                cardNumber == null ? null : card(cardNumber), cardNumber != null);
    }

    @Test
    void automaticCaptureSucceedsAndPostsToLedger() {
        PaymentIntent p = service.create(merchant, create(10000, null, "4242424242424242"), "key1", "1.1.1.1");

        assertThat(p.getStatus()).isEqualTo(PaymentIntent.SUCCEEDED);
        assertThat(p.getAmountCaptured()).isEqualTo(10000);
        assertThat(p.getCardLast4()).isEqualTo("4242");
        assertThat(postings).hasSize(1);
        assertThat(postings.get(0).reference()).isEqualTo(p.getId() + ":capture");
        verify(outbox).add(eq(Outbox.EVENT), org.mockito.ArgumentMatchers.endsWith("payment_intent.succeeded"), any());
    }

    @Test
    void declinedCardFailsWithoutLedgerPosting() {
        PaymentIntent p = service.create(merchant, create(10000, null, "4000000000000002"), null, null);

        assertThat(p.getStatus()).isEqualTo(PaymentIntent.FAILED);
        assertThat(p.getDeclineCode()).isEqualTo("generic_decline");
        verify(outbox, never()).add(eq(Outbox.LEDGER), anyString(), any());
    }

    @Test
    void riskBlockStopsPayment() {
        when(risk.score(any(), any(), any())).thenReturn(new RiskClient.Verdict("block", 95, List.of("velocity")));
        PaymentIntent p = service.create(merchant, create(10000, null, "4242424242424242"), null, null);

        assertThat(p.getStatus()).isEqualTo(PaymentIntent.FAILED);
        assertThat(p.getDeclineCode()).isEqualTo("fraud_suspected");
        assertThat(postings).isEmpty();
    }

    @Test
    void manualCaptureFlow() {
        PaymentIntent p = service.create(merchant, create(5000, "manual", "4242424242424242"), null, null);
        assertThat(p.getStatus()).isEqualTo(PaymentIntent.REQUIRES_CAPTURE);
        assertThat(postings).isEmpty();

        service.capture(merchant, p.getId(), new Requests.Capture(4000L));
        assertThat(p.getStatus()).isEqualTo(PaymentIntent.SUCCEEDED);
        assertThat(p.getAmountCaptured()).isEqualTo(4000);
        assertThat(postings).hasSize(1);

        // capturing twice is not allowed
        assertThatThrownBy(() -> service.capture(merchant, p.getId(), null)).isInstanceOf(ApiException.class);
    }

    @Test
    void cannotRefundMoreThanCaptured() {
        PaymentIntent p = service.create(merchant, create(5000, null, "4242424242424242"), null, null);
        service.refund(merchant, new Requests.CreateRefund(p.getId(), 3000L, null));

        assertThatThrownBy(() -> service.refund(merchant, new Requests.CreateRefund(p.getId(), 2001L, null)))
                .isInstanceOf(ApiException.class);
        Refund last = service.refund(merchant, new Requests.CreateRefund(p.getId(), null, "requested_by_customer"));
        assertThat(last.getAmount()).isEqualTo(2000);
        assertThat(p.getAmountRefunded()).isEqualTo(5000);
    }

    @Test
    void cancelOnlyBeforeCapture() {
        PaymentIntent p = service.create(merchant, create(5000, "manual", null), null, null);
        service.cancel(merchant, p.getId());
        assertThat(p.getStatus()).isEqualTo(PaymentIntent.CANCELED);
        assertThatThrownBy(() -> service.confirm(merchant, p.getId(), new Requests.Confirm(card("4242424242424242")), null))
                .isInstanceOf(ApiException.class);
    }

    /**
     * Property test from the proposal: 1000 random payment / refund sequences,
     * after all of them the ledger has to balance and match the payments.
     */
    @Test
    void randomSequencesKeepLedgerBalanced() {
        Random rnd = new Random(42);
        String[] cards = {"4242424242424242", "4242424242424242", "4242424242424242", "4000000000000002",
                "4000000000009995", "5555555555554444"};
        long expectedCaptured = 0;
        long expectedRefunded = 0;

        for (int i = 0; i < 1000; i++) {
            long amount = 50 + rnd.nextInt(200_000);
            String capture = rnd.nextBoolean() ? "automatic" : "manual";
            PaymentIntent p = service.create(merchant, create(amount, capture, cards[rnd.nextInt(cards.length)]), null, null);

            if (PaymentIntent.REQUIRES_CAPTURE.equals(p.getStatus())) {
                if (rnd.nextInt(4) == 0) {
                    service.cancel(merchant, p.getId());
                } else {
                    long part = 1 + rnd.nextLong(p.getAmount());
                    service.capture(merchant, p.getId(), new Requests.Capture(part));
                }
            }
            if (PaymentIntent.SUCCEEDED.equals(p.getStatus())) {
                expectedCaptured += p.getAmountCaptured();
                int nRefunds = rnd.nextInt(4);
                for (int r = 0; r < nRefunds; r++) {
                    long want = 1 + rnd.nextLong(p.getAmountCaptured());
                    try {
                        Refund refund = service.refund(merchant, new Requests.CreateRefund(p.getId(), want, null));
                        expectedRefunded += refund.getAmount();
                    } catch (ApiException e) {
                        // asked for more than left, that's fine, it must just be rejected
                        assertThat(want).isGreaterThan(p.refundable());
                    }
                }
            }
            assertThat(p.getAmountRefunded()).isLessThanOrEqualTo(p.getAmountCaptured());
        }

        Map<String, Long> balances = new HashMap<>();
        for (LedgerPostings.Transaction t : postings) {
            assertThat(LedgerPostingsTest.debits(t)).isEqualTo(LedgerPostingsTest.credits(t));
            for (LedgerPostings.Entry e : t.entries()) {
                assertThat(e.amount()).isPositive();
                long signed = e.direction().equals("debit") ? e.amount() : -e.amount();
                balances.merge(e.account(), signed, Long::sum);
            }
        }
        // all accounts together always sum to zero
        assertThat(balances.values().stream().mapToLong(Long::longValue).sum()).isZero();
        // receivable = captured - refunded
        assertThat(balances.getOrDefault(LedgerPostings.RECEIVABLE, 0L)).isEqualTo(expectedCaptured - expectedRefunded);
        // no reference posted twice
        assertThat(postings.stream().map(LedgerPostings.Transaction::reference).distinct().count())
                .isEqualTo(postings.size());
        verify(outbox, atLeastOnce()).add(eq(Outbox.LEDGER), anyString(), any());
    }
}
