CREATE TABLE currencies (
    code varchar(3) PRIMARY KEY,
    name text NOT NULL
);

CREATE TABLE rates (
    code varchar(3) REFERENCES currencies(code),
    rate_date date NOT NULL,
    value numeric(38,18) NOT NULL CHECK (value > 0),
    PRIMARY KEY (code, rate_date)
);

CREATE TABLE subscriptions (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code varchar(3) NOT NULL REFERENCES currencies(code),
    threshold numeric(38,18) NOT NULL CHECK (threshold > 0),
    direction varchar(5) NOT NULL CHECK (direction IN ('above', 'below'))
);
