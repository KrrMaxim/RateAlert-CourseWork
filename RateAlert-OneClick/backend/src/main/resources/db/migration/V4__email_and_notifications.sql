ALTER TABLE subscriptions ADD COLUMN email varchar(254);

CREATE TABLE notifications (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    subscription_id bigint NOT NULL REFERENCES subscriptions(id) ON DELETE CASCADE,
    code varchar(3) NOT NULL REFERENCES currencies(code),
    rate_value numeric(38,18) NOT NULL,
    created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX subscriptions_alert_idx ON subscriptions (code, notified);
CREATE INDEX notifications_subscription_idx ON notifications (subscription_id);

CREATE TABLE users (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email varchar(254) NOT NULL UNIQUE,
    password_hash varchar(256) NOT NULL,
    created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE subscriptions ADD COLUMN user_id bigint REFERENCES users(id);
CREATE INDEX subscriptions_user_idx ON subscriptions (user_id, id);
