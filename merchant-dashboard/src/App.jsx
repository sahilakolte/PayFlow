import { useEffect, useState } from 'react';
import { useApi } from './api.js';

const pages = [
  { id: 'payments', title: 'Payments' },
  { id: 'balance', title: 'Balance' },
  { id: 'webhooks', title: 'Webhooks' },
];

function date(value) {
  if (!value) return '—';
  const parsed = new Date(typeof value === 'number' ? value * 1000 : value);
  return Number.isNaN(parsed.valueOf()) ? '—' : parsed.toLocaleString();
}

function money(amount, currency) {
  const format = new Intl.NumberFormat(undefined, { style: 'currency', currency: currency.toUpperCase() });
  return format.format(amount / 10 ** format.resolvedOptions().maximumFractionDigits);
}

function Badge({ value }) {
  return <span className={`badge badge--${value}`}>{value.replaceAll('_', ' ')}</span>;
}

function Panel({ result, children }) {
  if (result.pending) return <p className="notice" role="status">Loading from PayFlow…</p>;
  if (result.error) {
    return <div className="notice notice--error" role="alert">
      <p>{result.error.status === 401
        ? 'The API key was rejected. Enter your merchant API key and connect again.'
        : result.error.status === 404
          ? 'This record could not be found.'
          : 'PayFlow is temporarily unavailable. Try again in a moment.'}</p>
      <button onClick={result.retry}>Try again</button>
    </div>;
  }
  if (!result.data) return null;
  return children(result.data);
}

function Table({ headings, children, label }) {
  return <div className="table-wrap" tabIndex={0} role="region" aria-label={label}>
    <table>
      <thead><tr>{headings.map((heading) => <th key={heading} scope="col">{heading}</th>)}</tr></thead>
      <tbody>{children}</tbody>
    </table>
  </div>;
}

function Payments({ apiKey }) {
  const result = useApi('/v1/payment_intents?limit=50', apiKey);
  return <Panel result={result}>{({ data }) => data.length
    ? <Table label="Payments" headings={['Payment', 'Status', 'Amount', 'Created', 'Idempotency key']}>
        {data.map((payment) => <tr key={payment.id}>
          <td><a href={`#/payments/${encodeURIComponent(payment.id)}`} className="mono">{payment.id}</a></td>
          <td><Badge value={payment.status} /></td>
          <td className="amount">{money(payment.amount, payment.currency)}</td>
          <td>{date(payment.created)}</td>
          <td className="mono">{payment.idempotency_key || '—'}</td>
        </tr>)}
      </Table>
    : <p className="notice">No payments yet.</p>}</Panel>;
}

function PaymentDetail({ apiKey, id }) {
  const path = `/v1/payment_intents/${encodeURIComponent(id)}`;
  const payment = useApi(path, apiKey);
  const ledger = useApi(payment.data ? `${path}/ledger` : null, apiKey);
  return <>
    <a href="#/payments" className="back">← All payments</a>
    <Panel result={payment}>{(item) => <div className="detail">
      <div>
        <p className="mono">{item.id}</p>
        <strong className="total">{money(item.amount, item.currency)}</strong>
      </div>
      <Badge value={item.status} />
      <dl>
        <div><dt>Created</dt><dd>{date(item.created)}</dd></div>
        <div><dt>Idempotency key</dt><dd className="mono">{item.idempotency_key || '—'}</dd></div>
        <div><dt>Risk verdict</dt><dd>{item.risk_verdict || '—'}</dd></div>
        <div><dt>Decline reason</dt><dd>{item.decline_code || '—'}</dd></div>
      </dl>
    </div>}</Panel>
    {payment.data && <section aria-labelledby="ledger-heading">
      <h2 id="ledger-heading">Ledger entries</h2>
      <Panel result={ledger}>{({ data }) => data.length
        ? <Table label="Ledger entries" headings={['Reference', 'Account', 'Direction', 'Amount']}>
          {data.flatMap((transaction) => transaction.entries.map((entry, index) => (
            <tr key={`${transaction.reference}-${index}`}>
              <td className="mono">{transaction.reference}</td>
              <td className="mono">{entry.account}</td>
              <td>{entry.direction}</td>
              <td className="amount">{money(entry.amount, entry.currency)}</td>
            </tr>
          )))}
        </Table>
        : <p className="notice">No ledger entries have posted for this payment yet. Refresh to check again.</p>
      }</Panel>
    </section>}
  </>;
}

function Balance({ apiKey }) {
  const result = useApi('/v1/balance', apiKey);
  return <Panel result={result}>{({ available, account }) => available.length
    ? <div className="balance-grid">{available.map((entry) => <article className="balance" key={entry.currency}>
      <h2>{entry.currency.toUpperCase()}</h2>
      <strong className="total">{money(entry.amount, entry.currency)}</strong>
      <p className="mono">{account}</p>
    </article>)}</div>
    : <p className="notice">No settled balance yet.</p>}</Panel>;
}

function Webhooks({ apiKey }) {
  const result = useApi('/v1/webhook_attempts', apiKey);
  return <Panel result={result}>{({ data }) => data.length
    ? <Table label="Webhook attempts" headings={['Event', 'Delivery', 'Attempt', 'HTTP status', 'Next retry', 'Created']}>
      {data.map((item) => <tr key={item.id}>
        <td><span className="event-type">{item.event_type}</span><small className="mono">{item.event_id}</small></td>
        <td><Badge value={item.success ? 'delivered' : item.dead_lettered ? 'dead_lettered' : 'retry'} /></td>
        <td>{item.attempt}</td>
        <td>{item.status_code ?? '—'}</td>
        <td>{date(item.next_retry_at)}</td>
        <td>{date(item.created_at)}</td>
      </tr>)}
    </Table>
    : <p className="notice">No webhook attempts yet.</p>}</Panel>;
}

function readRoute() {
  const match = location.hash.match(/^#\/payments\/(pi_[A-Za-z0-9]+)$/);
  if (match) return { page: 'payments', payment: match[1] };
  const page = pages.find(({ id }) => location.hash === `#/${id}`)?.id || 'payments';
  return { page };
}

function Connection({ apiKey, connect }) {
  const [value, setValue] = useState('');
  return <form className="connection" onSubmit={(event) => {
    event.preventDefault();
    if (value.trim()) {
      connect(value.trim());
      setValue('');
    }
  }}>
    <label htmlFor="merchant-key">Merchant API key</label>
    <div className="key-field">
      <input id="merchant-key" type="password" autoComplete="off" required value={value}
        onChange={(event) => setValue(event.target.value)} />
      <button type="submit">Connect</button>
      {apiKey && <button type="button" className="secondary" onClick={() => connect('')}>Disconnect</button>}
    </div>
  </form>;
}

export function App() {
  const [route, setRoute] = useState(readRoute);
  const [apiKey, setApiKey] = useState(() => sessionStorage.getItem('payflow-merchant-key') || '');
  const version = useApi('/version', '');

  useEffect(() => {
    const onChange = () => setRoute(readRoute());
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);

  function connect(key) {
    if (key) sessionStorage.setItem('payflow-merchant-key', key);
    else sessionStorage.removeItem('payflow-merchant-key');
    setApiKey(key);
  }

  const active = pages.find(({ id }) => id === route.page);
  return <>
    <header>
      <div className="masthead">
        <a className="brand" href="#/payments">Pay<span>Flow</span></a>
        <div className="build" aria-live="polite">
          {version.data ? <>
            <span className="signal" aria-hidden="true" />
            <span>Build <strong className="mono">{version.data.version}</strong></span>
            {version.data.build_time && <time dateTime={version.data.build_time}>{date(version.data.build_time)}</time>}
          </> : <span>{version.pending ? 'Checking build…' : 'Build unavailable'}</span>}
        </div>
      </div>
      <nav aria-label="Merchant dashboard">
        {pages.map(({ id, title }) => <a key={id} href={`#/${id}`} aria-current={id === route.page ? 'page' : undefined}>
          {title}
        </a>)}
      </nav>
    </header>
    <main>
      <div className="page-head">
        <h1>{route.payment ? 'Payment details' : active.title}</h1>
        <Connection apiKey={apiKey} connect={connect} />
      </div>
      {!apiKey ? <p className="notice">Connect with your merchant API key to view account activity.</p>
        : route.payment ? <PaymentDetail apiKey={apiKey} id={route.payment} />
          : route.page === 'balance' ? <Balance apiKey={apiKey} />
            : route.page === 'webhooks' ? <Webhooks apiKey={apiKey} />
              : <Payments apiKey={apiKey} />}
    </main>
  </>;
}
