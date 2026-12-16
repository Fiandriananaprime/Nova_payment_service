ALTER TABLE transactions
    ADD COLUMN checkout_request_hash CHAR(64),
    ADD COLUMN provider_action_url TEXT,
    ADD COLUMN order_callback_delivered_status transaction_status;

CREATE UNIQUE INDEX uq_transactions_checkout_order
    ON transactions (order_id)
    WHERE checkout_request_hash IS NOT NULL;
