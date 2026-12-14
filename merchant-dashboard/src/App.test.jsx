import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App.jsx';

const item = {
  id: 'pi_mock', amount: 49900, currency: 'inr', status: 'succeeded', created: 1760000000,
  idempotency_key: 'test-order-1', risk_verdict: 'allow',
};
const mockBodies = {
  '/version': { version: 'demo-sha', build_time: '2025-10-09T10:00:00Z' },
  '/v1/payment_intents?limit=50': { data: [item] },
  '/v1/payment_intents/pi_mock': item,
  '/v1/payment_intents/pi_mock/ledger': { data: [{ reference: 'pi_mock:capture',
    entries: [{ account: 'merchant:mer_demo:balance', direction: 'credit', amount: 49900, currency: 'inr' }] }] },
  '/v1/balance': { account: 'merchant:mer_demo:balance', available: [{ amount: 49900, currency: 'inr' }] },
  '/v1/webhook_attempts': { data: [{ id: 1, event_type: 'payment_intent.failed', event_id: 'evt_1',
    attempt: 5, status_code: 503, dead_lettered: true }] },
};
const reply = (body, status = 200) => new Response(JSON.stringify(body), { status });
let fetchMock;

beforeEach(() => {
  history.replaceState(null, '', '/');
  sessionStorage.setItem('payflow-merchant-key', 'test-key');
  fetchMock = vi.fn((path) => Promise.resolve(mockBodies[path] ? reply(mockBodies[path]) : reply({}, 404)));
  vi.stubGlobal('fetch', fetchMock);
});

afterEach(() => {
  cleanup();
  sessionStorage.clear();
  vi.unstubAllGlobals();
});

describe('merchant dashboard', () => {
  it('shows the API build and authenticated payment data', async () => {
    render(<App />);
    await screen.findByText('demo-sha');
    await screen.findByText('test-order-1');
    expect(screen.getByRole('link', { name: 'pi_mock' }).getAttribute('href')).toBe('#/payments/pi_mock');
    expect(fetchMock).toHaveBeenCalledWith('/v1/payment_intents?limit=50',
      expect.objectContaining({ headers: { Authorization: 'Bearer test-key' } }));
  });

  it('loads ledger entries for the selected payment', async () => {
    history.replaceState(null, '', '/#/payments/pi_mock');
    render(<App />);
    await screen.findByText('pi_mock:capture');
    const table = screen.getByRole('table');
    expect(within(table).getByText('merchant:mer_demo:balance')).toBeTruthy();
  });

  it('shows the balance and dead-lettered delivery attempts', async () => {
    history.replaceState(null, '', '/#/balance');
    render(<App />);
    await screen.findByText('INR');
    location.hash = '#/webhooks';
    await screen.findByText('dead lettered');
    expect(screen.getByText('503')).toBeTruthy();
  });

  it('lets a merchant connect and recover from a 401', async () => {
    sessionStorage.clear();
    fetchMock.mockImplementationOnce(() => Promise.resolve(reply(mockBodies['/version'])));
    fetchMock.mockImplementationOnce(() => Promise.resolve(reply({}, 401)));
    render(<App />);
    expect(screen.getByText(/connect with your merchant/i)).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Merchant API key'), { target: { value: 'expired' } });
    fireEvent.click(screen.getByRole('button', { name: 'Connect' }));
    await screen.findByText(/api key was rejected/i);
    fireEvent.change(screen.getByLabelText('Merchant API key'), { target: { value: 'valid' } });
    fireEvent.click(screen.getByRole('button', { name: 'Connect' }));
    await screen.findByText('test-order-1');
  });

  it('retries a transient rollout error and shows recovered data', async () => {
    let versionRequests = 0;
    fetchMock.mockImplementation((path) => Promise.resolve(
      path === '/version' && ++versionRequests === 1 ? reply({}, 503) : reply(mockBodies[path]),
    ));
    render(<App />);
    await screen.findByText('demo-sha');
    expect(fetchMock.mock.calls.filter(([path]) => path === '/version')).toHaveLength(2);
  });
});
