PAYFLOW_SERVICES = %w[payments-api ledger-service webhook-dispatcher risk-service].freeze
PAYFLOW_FIELDS = %w[level service request_id merchant_id idempotency_key status latency_ms
                    decline_reason risk_verdict version message http_method path outcome attempt
                    retry_in_ms event_type replayed payment_intent].freeze
CARD_NUMBER = /(?<![0-9])(?<![0-9][ -])(?:[0-9][ -]?){12,18}[0-9](?![ -]?[0-9])/
SECRET = /\b(?:sk_(?:test|live)_|whsec_)[A-Za-z0-9_-]+/

def redact(value)
  value.gsub(CARD_NUMBER) { |match| "**** **** **** #{match.delete(' -')[-4, 4]}" }
       .gsub(SECRET, '[REDACTED]')
end

def filter(event)
  log = event.get('[payflow]')
  return [] unless PAYFLOW_SERVICES.include?(log['service'])

  clean = PAYFLOW_FIELDS.each_with_object({}) do |field, acc|
    value = log[field]
    acc[field] = case value
                 when String then redact(value)
                 when Numeric then redact(value.to_s) == value.to_s ? value : nil
                 when TrueClass, FalseClass then value
                 end
  end
  clean['event'] = if log['event'].is_a?(String)
                     redact(log['event'])
                   elsif log['http_method']
                     'http_request'
                   elsif log['service'] == 'payments-api' && %w[succeeded declined].include?(log['outcome'])
                     'payment_result'
                   elsif log['service'] == 'webhook-dispatcher' && log['outcome']
                     'webhook_delivery'
                   else
                     'application_log'
                   end
  clean['timestamp'] = event.get('@timestamp').to_iso8601
  clean['@timestamp'] = event.get('@timestamp')
  clean['message'] ||= clean['event']
  duration = log['duration_ms']
  clean['latency_ms'] ||= duration if duration.is_a?(Numeric) && duration.between?(0, 86_400_000)
  clean['decline_reason'] ||= redact(log['decline_code']) if log['decline_code'].is_a?(String)
  clean['replayed'] = clean['replayed'] == true || clean['replayed'] == 'true'
  %w[status latency_ms attempt retry_in_ms].each do |field|
    clean[field] = Integer(clean[field], exception: false) unless clean[field].nil?
  end
  if event.get('[kubernetes]')
    clean['kubernetes'] = %w[namespace pod container node].each_with_object({}) do |field, acc|
      value = event.get("[kubernetes][#{field}][name]") || event.get("[kubernetes][#{field}]")
      acc[field] = redact(value) if value.is_a?(String)
    end
  end
  [LogStash::Event.new(clean)]
end
