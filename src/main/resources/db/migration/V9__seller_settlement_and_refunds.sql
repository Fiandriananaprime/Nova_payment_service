ALTER TABLE seller_balances
    ADD COLUMN debt_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_seller_balance_debt_non_negative CHECK (debt_amount >= 0);

ALTER TABLE transactions
    ADD COLUMN seller_balance_settled_at TIMESTAMPTZ(6);

UPDATE transactions
SET seller_balance_settled_at = updated_at
WHERE status = 'completed';

CREATE TABLE seller_balance_ledger (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    seller_id UUID NOT NULL,
    source_type VARCHAR(16) NOT NULL,
    source_id UUID NOT NULL,
    amount NUMERIC(19, 4) NOT NULL,
    commission NUMERIC(19, 4) NOT NULL DEFAULT 0,
    currency CHAR(3) NOT NULL DEFAULT 'MGA',
    created_at TIMESTAMPTZ(6) NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_seller_balance_ledger_source_type CHECK (source_type IN ('sale', 'refund')),
    CONSTRAINT uq_seller_balance_ledger_source UNIQUE (source_type, source_id)
);

CREATE INDEX idx_seller_balance_ledger_seller_date
    ON seller_balance_ledger (seller_id, created_at DESC);

ALTER TABLE refunds
    ADD COLUMN idempotency_key VARCHAR(128),
    ADD COLUMN provider_reference VARCHAR(255),
    ADD COLUMN failure_reason TEXT;

CREATE UNIQUE INDEX uq_refunds_idempotency_key
    ON refunds (idempotency_key)
    WHERE idempotency_key IS NOT NULL;
