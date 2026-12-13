flowchart LR
    C[Client] --> GW[API Gateway]
    GW --> CAT[Catalog Service]
    GW --> CUS[Customer Service]
    GW --> ORD[Order Service]
    CAT --- R[(Redis cache)]
    CAT --- DB1[(Postgres)]
    CUS --- DB2[(Postgres)]
    ORD --- DB3[(Postgres + outbox)]
    ORD -- OrderPlaced --> K{{Kafka}}
    K --> BIL[Billing Service]
    K --> RAT[Rating Service]
    RAT -- UsageRated --> K
    BIL --- DB4[(Postgres)]
    BIL -- InvoiceGenerated --> K
    SP[Spark job] -. 1B usage records .-> RAT