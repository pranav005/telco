ALTER TABLE products
    ADD CONSTRAINT chk_price_positive CHECK (price >= 0);