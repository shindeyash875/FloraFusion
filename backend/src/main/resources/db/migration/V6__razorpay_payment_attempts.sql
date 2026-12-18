CREATE TABLE payment_attempts (
    gateway_order_id VARCHAR(100) PRIMARY KEY,
    checkout_hash VARCHAR(64) NOT NULL,
    amount_paise BIGINT NOT NULL CHECK (amount_paise > 0),
    currency VARCHAR(3) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at TIMESTAMP WITH TIME ZONE,
    payment_id VARCHAR(100) UNIQUE,
    order_number VARCHAR(100)
);
