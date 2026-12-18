ALTER TABLE users ADD COLUMN platform_role VARCHAR(32) NOT NULL DEFAULT 'USER';
ALTER TABLE users ADD COLUMN status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE users ADD COLUMN token_version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE TABLE revoked_tokens (
    jti VARCHAR(64) PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_revoked_tokens_user ON revoked_tokens(user_id);
CREATE INDEX idx_revoked_tokens_expires ON revoked_tokens(expires_at);

ALTER TABLE organizations ADD COLUMN billing_email VARCHAR(255);
ALTER TABLE organizations ADD COLUMN status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE organizations ADD COLUMN default_currency VARCHAR(3) NOT NULL DEFAULT 'USD';
ALTER TABLE organizations ADD COLUMN tax_rate_bps INTEGER NOT NULL DEFAULT 800;
ALTER TABLE organizations ADD COLUMN auto_charge_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE organizations ADD COLUMN invoice_prefix VARCHAR(16) NOT NULL DEFAULT 'INV';
ALTER TABLE organizations ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE INDEX idx_org_memberships_user ON org_memberships(user_id);

ALTER TABLE subscription_plans ADD COLUMN currency VARCHAR(3) NOT NULL DEFAULT 'USD';
ALTER TABLE subscription_plans ADD COLUMN trial_days INTEGER NOT NULL DEFAULT 0;
ALTER TABLE subscription_plans ADD COLUMN included_seats INTEGER NOT NULL DEFAULT 5;
ALTER TABLE subscription_plans ADD COLUMN extra_seat_price_cents INTEGER NOT NULL DEFAULT 1500;
ALTER TABLE subscription_plans ADD COLUMN api_calls_limit BIGINT NOT NULL DEFAULT 10000;
ALTER TABLE subscription_plans ADD COLUMN storage_mb_limit BIGINT NOT NULL DEFAULT 1024;
ALTER TABLE subscription_plans ADD COLUMN features_description VARCHAR(500);
ALTER TABLE subscription_plans ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE subscription_plans ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE subscriptions ADD COLUMN trial_ends_at TIMESTAMPTZ;
ALTER TABLE subscriptions ADD COLUMN current_period_start TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE subscriptions ADD COLUMN cancel_at_period_end BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE subscriptions ADD COLUMN currency VARCHAR(3) NOT NULL DEFAULT 'USD';
ALTER TABLE subscriptions ADD COLUMN idempotency_key VARCHAR(128) UNIQUE;
ALTER TABLE subscriptions ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE subscriptions ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

CREATE INDEX idx_subscriptions_org_status ON subscriptions(organization_id, status);
CREATE INDEX idx_subscriptions_period_end ON subscriptions(current_period_end);

CREATE TABLE subscription_history (
    id UUID PRIMARY KEY,
    subscription_id UUID NOT NULL REFERENCES subscriptions(id),
    organization_id UUID NOT NULL REFERENCES organizations(id),
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    from_plan_id UUID REFERENCES subscription_plans(id),
    to_plan_id UUID NOT NULL REFERENCES subscription_plans(id),
    from_seats INTEGER,
    to_seats INTEGER NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    reason VARCHAR(255),
    actor_user_id UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_subscription_history_sub ON subscription_history(subscription_id, created_at);

ALTER TABLE invoices ADD COLUMN invoice_number VARCHAR(64);
UPDATE invoices SET invoice_number = 'INV-' || REPLACE(CAST(id AS VARCHAR(64)), '-', '') WHERE invoice_number IS NULL;
ALTER TABLE invoices ALTER COLUMN invoice_number SET NOT NULL;
ALTER TABLE invoices ADD CONSTRAINT uq_invoices_invoice_number UNIQUE (invoice_number);

ALTER TABLE invoices ADD COLUMN currency VARCHAR(3) NOT NULL DEFAULT 'USD';
ALTER TABLE invoices ADD COLUMN subtotal_cents INTEGER NOT NULL DEFAULT 0;
ALTER TABLE invoices ADD COLUMN due_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE invoices ADD COLUMN period_start TIMESTAMPTZ;
ALTER TABLE invoices ADD COLUMN period_end TIMESTAMPTZ;
ALTER TABLE invoices ADD COLUMN idempotency_key VARCHAR(128) UNIQUE;
ALTER TABLE invoices ADD COLUMN notes VARCHAR(500);
ALTER TABLE invoices ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
ALTER TABLE invoices ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

CREATE INDEX idx_invoices_org_issued ON invoices(organization_id, issued_at);
CREATE INDEX idx_invoices_sub_status ON invoices(subscription_id, status);

CREATE TABLE invoice_line_items (
    id UUID PRIMARY KEY,
    invoice_id UUID NOT NULL REFERENCES invoices(id),
    description VARCHAR(255) NOT NULL,
    item_type VARCHAR(32) NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price_cents INTEGER NOT NULL,
    amount_cents INTEGER NOT NULL,
    plan_code_snapshot VARCHAR(64),
    currency VARCHAR(3) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_invoice_line_items_invoice ON invoice_line_items(invoice_id);

ALTER TABLE payment_records ADD COLUMN organization_id UUID REFERENCES organizations(id);
ALTER TABLE payment_records ADD COLUMN currency VARCHAR(3) NOT NULL DEFAULT 'USD';
ALTER TABLE payment_records ADD COLUMN idempotency_key VARCHAR(128) UNIQUE;
ALTER TABLE payment_records ADD COLUMN failure_code VARCHAR(64);
ALTER TABLE payment_records ADD COLUMN failure_reason VARCHAR(255);
ALTER TABLE payment_records ADD COLUMN attempt_number INTEGER NOT NULL DEFAULT 1;
ALTER TABLE payment_records ADD COLUMN next_retry_at TIMESTAMPTZ;
ALTER TABLE payment_records ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE INDEX idx_payment_records_invoice ON payment_records(invoice_id, created_at);
CREATE INDEX idx_payment_records_retry ON payment_records(status, next_retry_at);

CREATE TABLE webhook_events (
    id UUID PRIMARY KEY,
    provider VARCHAR(32) NOT NULL,
    external_event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload_json TEXT NOT NULL,
    signature VARCHAR(255),
    status VARCHAR(32) NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    next_retry_at TIMESTAMPTZ,
    last_error VARCHAR(500),
    received_at TIMESTAMPTZ NOT NULL,
    processed_at TIMESTAMPTZ,
    UNIQUE (provider, external_event_id)
);

CREATE INDEX idx_webhook_events_status_retry ON webhook_events(status, next_retry_at);

CREATE TABLE usage_records (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL REFERENCES organizations(id),
    subscription_id UUID NOT NULL REFERENCES subscriptions(id),
    metric_name VARCHAR(64) NOT NULL,
    quantity BIGINT NOT NULL,
    idempotency_key VARCHAR(128) UNIQUE,
    recorded_at TIMESTAMPTZ NOT NULL,
    billing_period_start TIMESTAMPTZ NOT NULL,
    billing_period_end TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_usage_records_org_metric ON usage_records(organization_id, metric_name, recorded_at);
CREATE INDEX idx_usage_records_sub_period ON usage_records(subscription_id, metric_name, billing_period_start);

CREATE TABLE idempotency_records (
    id UUID PRIMARY KEY,
    scope VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    resource_id UUID,
    response_status INTEGER NOT NULL,
    response_body TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    UNIQUE (scope, idempotency_key)
);

