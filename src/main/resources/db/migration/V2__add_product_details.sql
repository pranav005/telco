-- Existing products have no values for the new fields.
ALTER TABLE products
    ALTER COLUMN price TYPE numeric USING price::text::numeric,
    ADD COLUMN type varchar(255),
    ADD COLUMN currency varchar(255),
    ADD COLUMN status varchar(255),
    ADD COLUMN created_at date;
