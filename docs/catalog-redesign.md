# Catalog service redesign: packages, bundles and products

Status: design complete, all decisions made. This document is the source of truth for the
catalog-service redesign. If code and this document disagree, stop and ask before changing
either.

Replace catalog's flat `products` table with a configurable package catalog: a package holds
bundles, bundles hold products (and, optionally, other bundles), products carry attributes, and
payment products carry versioned prices. Catalog validates a package when it is published, and
validates a customer's selection when an order is placed. Customers see only published packages,
with their current prices.

## Contents

1. [Decisions](#1-decisions)
2. [Current state and goal](#2-current-state-and-goal)
3. [Glossary](#3-glossary)
4. [Domain model](#4-domain-model)
5. [Tables](#5-tables)
6. [Package lifecycle and publish validation](#6-package-lifecycle-and-publish-validation)
7. [Customer API](#7-customer-api)
8. [Admin API](#8-admin-api)
9. [Price versioning](#9-price-versioning)
10. [Order validation endpoint](#10-order-validation-endpoint)
11. [Migration from the current model](#11-migration-from-the-current-model)
12. [Implementation steps](#12-implementation-steps)
13. [Risks](#13-risks)
14. [Out of scope](#14-out-of-scope)

## 1. Decisions

| Topic | Decision |
|---|---|
| Tables | Separate `package`, `bundle` and `product` tables. Bundles can nest: a bundle may hold bundles and products, one or more of each. |
| Nesting | A capability for admins and future scenarios. The iPhone example has no nested bundle. Stored as `parent_bundle_id` on `package_bundle`, not in a separate table. |
| Identifiers | Business IDs (`PKG_...`, `BND_...`, `PO_...`) are the primary keys of `package`, `bundle` and `product`, and every reference uses them (`package_id`, `bundle_id`, `product_id`). No numeric ids, except `product_price.id`, because a price has no business ID. IDs are permanent once a package is ACTIVE. |
| Bundle reuse | Optional: a bundle may belong to one package or be shared. Its contents, place in the tree, rules and order are always per package. |
| Attributes | Product level only, as name/value rows. `is_active` is a column, the one universal field. |
| Publish | Structural rules S1-S10 run when a package moves `DRAFT` to `ACTIVE`. |
| Selection rules | On the row that places a bundle in a package (`package_bundle`): `required`, `min_select`, `max_select`, `display_order`. |
| Prices | Versioned `product_price` with validity dates. `charge_type` lives there, not on `product`. No price ID is exposed. Orders send the expected amount. |
| Payment products | A PAYMENT product is anything with a charge, and the charge may be zero. Only PAYMENT bundles must hold them. |
| Product deactivation | Not part of this implementation. Products are not switched off individually; to stop selling, retire the package. The `is_active` column stays in the schema (always true, nothing changes it) and is reserved for a later feature. |
| Editing ACTIVE packages | Structure is frozen once ACTIVE. A change means a new package. Prices can still change, through new price versions. |
| Order validation | A catalog endpoint, `POST /packages/{packageId}/selections/validate`. Order-service calls it and snapshots the result; billing can re-check a selection with it, including for packages retired after the order (`includeRetired=true`). |
| Status | Only `package` has a lifecycle status. Association rows (`package_bundle`, `bundle_product`) have no status or active flag of their own: whether a bundle or product is visible or orderable is always derived from its package's `status` at query time. One source of truth, so retiring a package is one row update and can never leave part of it visible. |

## 2. Current state and goal

Today, on `main`:

- One table, `products` (migrations `V1`-`V3`): `id`, `name`, `price numeric`, `type`,
  `currency`, `status`, `created_at`.
- `ProductType`: `DEVICE`, `ACCESSORIES`, `SUBSCRIPTION`. `ProductStatus`: `NEW`, `ACTIVE`,
  `INACTIVE`.
- Endpoints: `GET /products`, `POST /products`, `GET /products/{id}`, `POST /products/search`.
- Prices are overwritten in place; there is no history.
- The only consumer is order-service's `CatalogClient`, which calls `POST /products/search` and
  reads `id`, `name`, `price`, `currency`, `productStatus`.

Goal:

- Model a sellable package (iPhone 17 Blue) with its specification, its payment options
  (one-time, 12, 24 or 36 months) and optional services (device insurance).
- Allow bundles to nest when an admin needs it.
- Per-package rules for what a customer must and may pick, and the order the UI shows it in.
- Versioned prices: a change never alters an earlier quote, and sales can be scheduled.
- A package cannot reach customers until it passes structural validation.
- Built inside the existing `catalog-service` module (Maven, Docker, compose, Flyway and CI stay).

## 3. Glossary

| Term | Meaning | Example | Customer sees |
|---|---|---|---|
| Package | What the customer buys | `PKG_IPHONE_17_BLUE` | "the product" |
| Bundle | A group inside a package, holding products and optionally other bundles, with selection rules | `BND_PAYMENT_OPTIONS` | a section: "Payment", "Protection" |
| Product | A component of a package: a specification, a payment option, or a service | `PO_12_IPHONE_17` | one choice in a section |
| Attribute | A name/value detail of a product | RAM = 8 GB | a spec sheet line |
| Price | A versioned charge for a PAYMENT product, valid for a period; may be zero | ₹7,000/month × 12 | the price shown |
| Publish / activate | Moving a package from `DRAFT` to `ACTIVE` after structural validation | `POST .../activate` | the package becomes visible |

"Product" now means a component, not the thing being bought. Code and APIs must use these
meanings consistently. The old `Product` entity and `/products` endpoints are removed
(section 11).

Business ID prefixes: `PKG_` packages, `BND_` bundles, `SPEC_` specification products, `PO_`
payment products, `SRV_` service products.

## 4. Domain model

```
package ──< package_bundle >── bundle
               │    ▲
               │    └── parent_bundle_id (same package; null = top level)
               │
               └──< bundle_product >── product ──< product_attribute
                                           └─────< product_price
```

- `package_bundle` has one row for **every bundle in a package's tree**, at any depth.
  `parent_bundle_id` is null for a top-level bundle and names the parent bundle for a nested
  one. A bundle holds its products through `bundle_product` and its child bundles through
  `package_bundle` rows that point to it.
- Not a separate `bundle_bundle` table: with every bundle of a package in one table, composite
  foreign keys still guarantee that a parent is in the same package and that products only go
  into bundles this package contains.
- Products are package-specific when their price differs by package (prices are per product), so
  `PO_12_IPHONE_17` exists once per package. Within one package, a product sits in exactly one
  bundle, and a bundle appears exactly once.
- Only PAYMENT products are charged. Billing only ever reads PAYMENT products and their price's
  `charge_type`. A SERVICE bundle can hold a PAYMENT product (paid insurance) or not (a free
  service).

The iPhone example:

```
PKG_IPHONE_17_BLUE
├── BND_IPHONE_17_BLUE_SPEC   SPECIFICATION, required, pick exactly 1
│   └── SPEC_IPHONE_17_BLUE       attributes: RAM, Storage, imageUrl, ...
├── BND_PAYMENT_OPTIONS       PAYMENT, required, pick exactly 1
│   ├── PO_OTC_IPHONE_17          ONE_TIME
│   ├── PO_12_IPHONE_17           MONTHLY × 12
│   ├── PO_24_IPHONE_17           MONTHLY × 24
│   └── PO_36_IPHONE_17           MONTHLY × 36
└── BND_DEVICE_INSURANCE      SERVICE, optional, pick exactly 1 if used
    └── PO_INS_MONTHLY_IP17       MONTHLY, no fixed term
```

A nested example, for illustration only:

```
PKG_EXAMPLE
├── BND_PROTECTION              parent: null
│   ├── SRV_SCREEN_REPLACEMENT  (product)
│   └── BND_DEVICE_INSURANCE    parent: BND_PROTECTION
│       └── PO_INS_MONTHLY      (product)
└── BND_PAYMENT_OPTIONS         parent: null
```

## 5. Tables

Keys: business IDs are the primary keys (`package_id = 'PKG_IPHONE_17_BLUE'`), and every
reference uses them, so every table reads directly without joins (`package_bundle` holds
`PKG_IPHONE_17_BLUE`, `BND_PAYMENT_OPTIONS`). The one numeric key is `product_price.id`, internal
and never exposed, because a price has no business ID. Business IDs are permanent once a package
is ACTIVE: orders and events hold copies, and every catalog row that references an ID would
have to change with it. A business ID can't be renamed once created: if one is mistyped, create
the package, bundle or product again under the correct ID and use that one; the mistyped row
stays unused. Enumerations are `varchar` with a `CHECK`, matching how `orders.status` is stored.
Seven tables in total.

### `package`

```sql
package_id    varchar(64)  PRIMARY KEY              -- PKG_IPHONE_17_BLUE
name          varchar(255) NOT NULL                 -- iPhone 17 Blue
status        varchar(16)  NOT NULL DEFAULT 'DRAFT'
              CHECK (status IN ('DRAFT', 'ACTIVE', 'RETIRED'))
activated_at  timestamptz                           -- set by activate
created_at    timestamptz  NOT NULL DEFAULT now()
updated_at    timestamptz  NOT NULL DEFAULT now()
```

### `bundle`

```sql
bundle_id     varchar(64)  PRIMARY KEY              -- BND_PAYMENT_OPTIONS
name          varchar(255) NOT NULL                 -- Payment options
bundle_type   varchar(16)  NOT NULL
              CHECK (bundle_type IN ('SPECIFICATION', 'PAYMENT', 'SERVICE'))
created_at    timestamptz  NOT NULL DEFAULT now()
```

### `product`

```sql
product_id    varchar(64)  PRIMARY KEY              -- PO_12_IPHONE_17
name          varchar(255) NOT NULL                 -- 12 monthly payments
product_type  varchar(16)  NOT NULL
              CHECK (product_type IN ('SPECIFICATION', 'PAYMENT', 'SERVICE'))
is_active     boolean      NOT NULL DEFAULT true
created_at    timestamptz  NOT NULL DEFAULT now()
```

No `charge_type` here: it lives on `product_price`. SERVICE products are services without a
charge of their own; a charged service is a PAYMENT product. Nothing changes `is_active` in this
implementation (there is no deactivation endpoint); it defaults to true and is reserved for a later
feature.

### `package_bundle` (the tree and the selection rules)

```sql
package_id         varchar(64) NOT NULL REFERENCES package (package_id) ON DELETE CASCADE
bundle_id          varchar(64) NOT NULL REFERENCES bundle (bundle_id)
parent_bundle_id   varchar(64)                      -- null = top-level bundle
required           boolean     NOT NULL             -- must the customer pick from it?
min_select         int         NOT NULL CHECK (min_select >= 0)
max_select         int                  CHECK (max_select IS NULL OR max_select >= min_select)
                                                    -- null = no upper limit
display_order      int         NOT NULL
PRIMARY KEY (package_id, bundle_id)                 -- a bundle appears once per package
FOREIGN KEY (package_id, parent_bundle_id)
        REFERENCES package_bundle (package_id, bundle_id) ON DELETE CASCADE
                                                    -- parent must be in the same package
CHECK (parent_bundle_id IS NULL OR parent_bundle_id <> bundle_id)
UNIQUE NULLS NOT DISTINCT (package_id, parent_bundle_id, display_order)
                                                    -- order unique among siblings,
                                                    -- top-level bundles included
```

How the rules read:

- The row that places a bundle in the package carries that bundle's rules.
- `min_select` and `max_select` count the bundle's **direct items** the customer picks: products,
  plus child bundles in which at least one product is picked.
- `required` applies whenever the bundle's parent is in play; for a top-level bundle, always.
- `max_select = 1` renders as radio buttons; otherwise checkboxes.
- `NULLS NOT DISTINCT` (Postgres 15+, we run 17) makes the uniqueness also cover top-level
  bundles, whose parent is null.

### `bundle_product`

```sql
package_id    varchar(64) NOT NULL
bundle_id     varchar(64) NOT NULL
product_id    varchar(64) NOT NULL REFERENCES product (product_id)
display_order int         NOT NULL                  -- 12, 24, 36 months top to bottom
PRIMARY KEY (package_id, bundle_id, product_id)
FOREIGN KEY (package_id, bundle_id)
        REFERENCES package_bundle (package_id, bundle_id) ON DELETE CASCADE
                                                    -- only into bundles this package has
UNIQUE (package_id, product_id)                     -- one bundle per product, per package
UNIQUE (package_id, bundle_id, display_order)
```

A bundle's products and child bundles share one display sequence (rule S10). That
cross-table ordering is checked at publish.

### `product_attribute`

```sql
product_id    varchar(64)   NOT NULL REFERENCES product (product_id) ON DELETE CASCADE
name          varchar(100)  NOT NULL                -- RAM
value         varchar(1000) NOT NULL                -- 8 GB
PRIMARY KEY (product_id, name)                      -- no two "RAM" rows on one product
```

Attributes are product level only. Package-level details (colour, image) go on the package's
specification product, for example an `imageUrl` attribute pointing at object storage. Values are
strings; nothing here is used in calculations.

### `product_price` (versioned)

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;          -- needed for the EXCLUDE below

id            bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY   -- internal, never exposed
product_id    varchar(64)   NOT NULL REFERENCES product (product_id)
charge_type   varchar(16)   NOT NULL CHECK (charge_type IN ('ONE_TIME', 'MONTHLY'))
amount        numeric(12,2) NOT NULL CHECK (amount >= 0)            -- per charge; may be zero
currency      char(3)       NOT NULL                                 -- INR
installments  int                                                    -- 12; null = no fixed term
valid_from    timestamptz   NOT NULL
valid_to      timestamptz                                            -- null = open-ended
created_by    varchar(255)  NOT NULL
created_at    timestamptz   NOT NULL DEFAULT now()
CHECK (valid_to IS NULL OR valid_to > valid_from)
CHECK (charge_type = 'MONTHLY' OR installments IS NULL)              -- one-time has no installments
CHECK (installments IS NULL OR installments > 0)
EXCLUDE USING gist (product_id WITH =,
                    tstzrange(valid_from, valid_to, '[)') WITH &&)  -- no overlapping prices
```

A price has no business ID: its `id` is internal and never exposed. Monthly insurance is
`MONTHLY` with `installments = null` (charged until cancelled); a 12-month plan is `MONTHLY` with
`installments = 12`.

## 6. Package lifecycle and publish validation

```
DRAFT ──activate (runs S1-S10)──> ACTIVE ──retire──> RETIRED
editable, invisible               visible, orderable  kept for history
```

A package is built freely as `DRAFT`. `activate` checks every rule below and either moves the
package to `ACTIVE` (setting `activated_at`) or returns `422` listing **every** violated rule, so
the admin can fix everything in one pass. Only `ACTIVE` packages are visible to customers or
orderable. Some rules are also enforced by the database at all times.

Status lives only on `package`. Retiring updates that one row; the package's `package_bundle`
and `bundle_product` rows, attributes and prices are untouched and kept for history. Every
customer-facing read (`GET /packages`, `GET /packages/{packageId}`, `selections/validate`) checks
the package's status first and never loads the tree of a package that isn't `ACTIVE`, except
`selections/validate` with `includeRetired=true`, which also accepts `RETIRED` packages for
billing's structure-only re-check (section 10). Do not add
status or active flags to association rows: a copy of the package's status could disagree with
it. To see association rows with their package's status, join to `package` (or use a view).

| ID | Rule | Enforced by |
|---|---|---|
| S1 | The package has at least one top-level bundle. | activate |
| S2 | Every bundle holds at least one item (a product or a child bundle), and at least `min_select` pickable items (active products, or child bundles that can be satisfied). | activate |
| S3 | `0 ≤ min_select ≤ max_select`; a bundle appears once per package; a parent is in the same package; a product is in one bundle per package, and only in bundles the package has; sibling bundle order is unique. | database |
| S4 | Exactly one top-level SPECIFICATION bundle, holding exactly one SPECIFICATION product. | activate |
| S5 | A PAYMENT bundle holds at least one PAYMENT product. Other bundles may hold PAYMENT products or not. | activate |
| S6 | Every PAYMENT product in the package has a price valid at activation time. | activate |
| S7 | All prices in the package share one currency. | activate |
| S8 | No cycles: following `parent_bundle_id` always reaches a top-level bundle. | activate |
| S9 | Nesting depth is at most 5 levels below the package. | activate |
| S10 | Within one bundle, display order is unique across its products and child bundles together. | activate |

Rule IDs appear in the `422` response and in test names, so each rule has a test that breaks it
on purpose. S8 matters because a cycle (A inside B inside A) would make every tree walk loop
forever.

## 7. Customer API

### `GET /packages/{packageId}`

Guarantees:

- Only `ACTIVE` packages; anything else is `404`.
- One query, no recursion: every row of the tree carries `package_id`, so catalog loads
  `package_bundle` and `bundle_product` with `WHERE package_id = ?` and assembles the tree in
  memory.
- Nested by construction: an item appears only under its parent bundle.
- Each bundle has one `items` list mixing products and child bundles, sorted by `display_order`.
- Only active products; a bundle left with nothing pickable is omitted.
- The current price for each PAYMENT product (`valid_from <= now() < valid_to`, or no
  `valid_to`). No price ID is exposed.
- Selection rules are included so the UI can choose radio buttons or checkboxes from the data. The
  UI only shows the rules; the validate endpoint (section 10) enforces them.

```json
{
  "packageId": "PKG_IPHONE_17_BLUE",
  "name": "iPhone 17 Blue",
  "bundles": [
    { "bundleId": "BND_IPHONE_17_BLUE_SPEC",
      "type": "SPECIFICATION", "required": true,
      "minSelect": 1, "maxSelect": 1,
      "items": [
        { "itemType": "PRODUCT",
          "productId": "SPEC_IPHONE_17_BLUE",
          "productType": "SPECIFICATION",
          "attributes": { "RAM": "8 GB", "Storage": "256 GB",
                          "imageUrl": "https://cdn.example/iphone17-blue.png" } } ] },
    { "bundleId": "BND_PAYMENT_OPTIONS",
      "type": "PAYMENT", "required": true,
      "minSelect": 1, "maxSelect": 1,
      "items": [
        { "itemType": "PRODUCT", "productId": "PO_12_IPHONE_17",
          "productType": "PAYMENT",
          "price": { "chargeType": "MONTHLY", "amount": 7000.00,
                     "currency": "INR", "installments": 12 } },
        { "itemType": "PRODUCT", "productId": "PO_24_IPHONE_17",
          "productType": "PAYMENT",
          "price": { "chargeType": "MONTHLY", "amount": 3700.00,
                     "currency": "INR", "installments": 24 } } ] },
    { "bundleId": "BND_DEVICE_INSURANCE",
      "type": "SERVICE", "required": false,
      "minSelect": 1, "maxSelect": 1,
      "items": [
        { "itemType": "PRODUCT", "productId": "PO_INS_MONTHLY_IP17",
          "productType": "PAYMENT",
          "price": { "chargeType": "MONTHLY", "amount": 299.00,
                     "currency": "INR", "installments": null } } ] }
  ]
}
```

A nested bundle is an item with `"itemType": "BUNDLE"` and its own `bundleId`, `type`,
`required`, `minSelect`, `maxSelect` and `items`.

### `GET /packages`

Active packages, summary only: `packageId`, `name`, and the specification product's `imageUrl`.

## 8. Admin API

A minimal surface to build and publish a package. Authentication is out of scope for now
(section 14), but everything lives under `/admin` so it can be added in one place.

| Endpoint | Does | Rules |
|---|---|---|
| `POST /admin/products` | Create a product with its attributes | ID unique; type valid |
| `POST /admin/products/{productId}/prices` | Add a price version (`valid_from`, optional `valid_to`); closes the open-ended current price at `valid_from` | PAYMENT products only; no overlap (database) |
| `POST /admin/bundles` | Create a bundle | ID unique |
| `POST /admin/packages` | Create a package in `DRAFT` | ID unique |
| `PUT /admin/packages/{packageId}/structure` | Replace the package's whole tree (bundles at any depth, with rules and order, and their products) in one request | `DRAFT` only (frozen once ACTIVE); S3 by the database |
| `POST /admin/packages/{packageId}/activate` | Validate and publish | S1-S10; `422` with all violations |
| `POST /admin/packages/{packageId}/retire` | Stop selling; keep for history | `ACTIVE` only |

One `PUT .../structure` keeps each change atomic: the whole tree is replaced in one transaction,
so the publish-time checks never see a half-updated tree.

## 9. Price versioning

- **Prices are inserted, never updated.** A change closes the current row's `valid_to` and
  inserts a new row starting at the same instant.
- A scheduled sale is a row with a future `valid_from`.
- The `EXCLUDE` constraint guarantees at most one price per product at any instant.
- **Orders don't depend on price history.** Orders snapshot the amount at checkout (section 10),
  so history exists for audit, support and scheduling, not for billing.

| product | amount | valid_from | valid_to |
|---|---|---|---|
| PO_12_IPHONE_17 | 7,000 | Jan 1 | Jan 15 10:00 |
| PO_12_IPHONE_17 | 6,300 (sale) | Jan 15 10:00 | Jan 20 |
| PO_12_IPHONE_17 | 7,000 | Jan 20 | (open) |

## 10. Order validation endpoint

There are two separate workflows: **catalog validation** when a package is published (section 6),
and **order validation** when an order is created. Catalog runs both. Order-service never
re-implements the selection rules.

### Order request (order-service API, for context)

```json
POST /orders
{ "customerId": "...",
  "packageId": "PKG_IPHONE_17_BLUE",
  "selections": [
    { "productId": "PO_12_IPHONE_17", "expectedAmount": 7000.00 } ] }
```

No bundle IDs are needed: a product sits in exactly one bundle per package, so its place in the
tree is known from `productId` alone.

### `POST /packages/{packageId}/selections/validate`

A read-only check: it changes nothing and can be called any number of times.

Query parameter `includeRetired` (default `false`): when `true`, a `RETIRED` package is also
accepted, for billing's safety check, because an order placed while the package was ACTIVE stays
valid after the package is retired. With `includeRetired=true`, validate checks only the package
structure, which was frozen while ACTIVE: every product belongs to this package and its bundle,
none is selected twice, and the `required`/`min_select`/`max_select` rules hold. It does not check
`is_active` or prices, `expectedAmount` must be omitted (a request with both `includeRetired=true`
and an `expectedAmount` is `400`), and each `200` item has no price fields (`chargeType`, `amount`,
`currency`, `installments`), because billing uses the order's own snapshot. `DRAFT` packages are
never validated.

What it checks:

1. The package is `ACTIVE` (or `RETIRED`, when `includeRetired=true`).
2. Every selected product belongs to this package, and none is selected twice. Each one is also
   active (only when `includeRetired` is false).
3. Walking the tree bottom-up: every bundle's picked direct items are within
   `min_select`/`max_select`, and every `required` bundle whose parent is in play has a pick.
4. If `expectedAmount` is given, it equals the product's current price (only when
   `includeRetired` is false).

Request:

```json
{ "selections": [
    { "productId": "PO_12_IPHONE_17", "expectedAmount": 7000.00 },
    { "productId": "PO_INS_MONTHLY_IP17", "expectedAmount": 299.00 } ] }
```

`200 OK`: valid, priced by catalog:

```json
{ "packageId": "PKG_IPHONE_17_BLUE",
  "items": [
    { "productId": "PO_12_IPHONE_17", "bundleId": "BND_PAYMENT_OPTIONS",
      "productType": "PAYMENT", "chargeType": "MONTHLY", "amount": 7000.00,
      "currency": "INR", "installments": 12 },
    { "productId": "PO_INS_MONTHLY_IP17", "bundleId": "BND_DEVICE_INSURANCE",
      "productType": "PAYMENT", "chargeType": "MONTHLY", "amount": 299.00,
      "currency": "INR", "installments": null } ] }
```

`404`: the package is unknown, a `DRAFT`, or `RETIRED` without `includeRetired=true`.

`422`: the selection breaks one or more rules:

```json
{ "violations": [
    { "rule": "MAX_SELECT", "bundleId": "BND_PAYMENT_OPTIONS",
      "message": "pick at most 1, got 2" },
    { "rule": "UNKNOWN_PRODUCT", "productId": "PO_99_X",
      "message": "not in this package" } ] }
```

Rule codes: `UNKNOWN_PRODUCT`, `INACTIVE_PRODUCT`, `DUPLICATE_PRODUCT`, `REQUIRED_BUNDLE`,
`MIN_SELECT`, `MAX_SELECT`.

`409`: a price changed since the customer saw it:

```json
{ "priceChanges": [
    { "productId": "PO_12_IPHONE_17",
      "expectedAmount": 7000.00, "currentAmount": 7500.00 } ] }
```

Behaviour:

- All violations are reported at once, like `activate`.
- `422` takes precedence over `409`: an invalid selection is reported as invalid even if a price
  also changed.
- Order-service calls it once, **before** its database transaction (as `createOrder` does with
  catalog today), then copies the returned `items` into the order. That copy is the price
  snapshot: priced by catalog, never by the client.
- Billing's safety check calls it with the order's selections, **without** `expectedAmount` and
  with `includeRetired=true`. The re-check is structure-only: the selection rules are re-checked,
  but `is_active` and prices are not, because the order's snapshot is authoritative and today's
  price may legitimately differ. So it can't fail because of later product or price changes, and
  an order stays checkable after its package is retired.
- If catalog is down, order creation fails with `503`, the same as today.

## 11. Migration from the current model

Database:

- `V4__catalog_packages.sql` creates the seven tables in section 5 (with
  `CREATE EXTENSION IF NOT EXISTS btree_gist` first). It does **not** drop `products`: the old
  model keeps working next to the new tables (`product` and `products` don't clash), so every
  step until step 8 builds and passes its tests.
- Step 8 adds `V5__drop_products.sql` (`DROP TABLE products`) together with removing the old
  code. Dropping is acceptable because the data is demo data and nothing is in production.
- `V1`-`V3` stay untouched; they are applied history.

Code:

- Remove `Product`, `ProductType`, `ProductStatus`, `ProductController`, `ProductService`,
  `ProductRepository`, their DTOs and their tests; replace them with the new model.
- Optionally rename the application from `demo` to `catalog-service` in `application.properties`.

**Breaking change for order-service.** Its `CatalogClient` calls `POST /products/search`, which
disappears. The catalog redesign and the order-service change must be merged together, or the
compose stack's `order` service breaks in between. In production you would instead run the old
and new APIs side by side (expand/contract) and remove the old one once order-service has moved.

## 12. Implementation steps

Each step ends with passing tests (Testcontainers Postgres, as CI expects) and is small enough to
review on its own.

1. **Migration `V4`**: the seven tables and their constraints; the old `products` table stays.
   Tests: Flyway applies on a fresh Postgres; constraint tests insert bad rows (overlapping prices, a product in two bundles of one
   package, a parent bundle in another package, `max_select < min_select`) and expect failures.
2. **Entities and repositories** for all seven tables.
3. **Admin: products, attributes, prices** (including closing the current price).
4. **Admin: bundles, packages, `PUT .../structure`**, including nested bundles.
5. **Activate and retire**: rules S1-S10, one failing test per rule; `422` lists all violations.
6. **`GET /packages/{packageId}` and `GET /packages`**: tree assembly, mixed item order, active
   filtering, current prices.
7. **`POST /packages/{packageId}/selections/validate`**: one shared tree model and rule evaluator,
   tested with flat and nested fixtures, one test per rule code, plus price-change,
   no-`expectedAmount`, and `includeRetired` cases (a RETIRED package is `404` by default and
   validated with `includeRetired=true`; a DRAFT package is `404` either way; structure-only
   re-check of a retired package ignores price changes and returns no price fields;
   `includeRetired=true` with an `expectedAmount` is `400`).
8. **Remove the old model**: `V5__drop_products.sql`, the old entity, endpoints, DTOs and tests.

Then: order-service (new request, calling the validate endpoint, the snapshot), designed
separately and merged together with this work.

## 13. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| A cycle in `parent_bundle_id` | Tree walks loop forever | S8 at publish; tree assembly also stops at the S9 depth limit as a safety net |
| Business IDs are the keys | A mistyped ID is referenced by every row under it, and copies reach orders and events | Review IDs before creating them; a mistyped ID is permanent, so create the item again under the correct ID and leave the mistyped one unused; deleting unused DRAFT items is on the roadmap |
| Frozen ACTIVE packages | Even a small change (dropping the 36-month plan) needs a new package and a retire | Accepted for now; package versions are on the roadmap |
| A price expires with no successor | A PAYMENT product has no current price; the package becomes unorderable | Reject price changes that leave a gap while the package is ACTIVE |
| `btree_gist` needs `CREATE EXTENSION` | Fails on managed databases without that privilege | Fine in the compose and Testcontainers Postgres; check before any managed deployment |
| Nesting makes selection validation harder | Rule checks must work bottom-up through the tree | One shared tree model and rule evaluator, tested with nested fixtures |
| Breaking API change for order-service | The compose `order` service breaks until both are merged | A coordinated merge (section 11) |

## 14. Out of scope

- **EMI billing** (monthly invoices, schedules, missed payments). The catalog already models it
  with `MONTHLY` and `installments`.
- **Rule processing beyond min/max**, for example "insurance only with the 24- or 36-month plan".
- **A Redis cache** for `GET /packages` (in `Architecture.md`), invalidated on activate, retire
  and price changes.
- **Admin authentication and authorization.**
- **Image upload**: only an `imageUrl` attribute is stored.
- **Package versions**: editing an ACTIVE package by activating a new version (today its
  structure is frozen).
- **Deleting unused DRAFT packages, bundles and products**, to clean up mistyped IDs.
- **Switching off individual products (product deactivation).** Today, retiring the package is the
  way to stop selling.
