CREATE TABLE subscriptions (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    plan_tier VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    payment_method_id VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL,
    cancelled_at TIMESTAMPTZ
);
